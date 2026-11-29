package com.bidvelocity.auction.service;

import com.bidvelocity.auction.client.PaymentClient;
import com.bidvelocity.auction.dto.AuctionRequest;
import com.bidvelocity.auction.dto.AuctionResponse;
import com.bidvelocity.auction.dto.PaymentRequest;
import com.bidvelocity.auction.entity.Auction;
import com.bidvelocity.auction.entity.AuctionStatus;
import com.bidvelocity.auction.exception.ResourceNotFoundException;
import com.bidvelocity.auction.repository.AuctionRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AuctionServiceTest {

    @Mock
    private AuctionRepository auctionRepository;

    @Mock
    private PaymentClient paymentClient;

    @InjectMocks
    private AuctionService auctionService;

    private Auction sampleAuction;

    @BeforeEach
    void setUp() {
        UsernamePasswordAuthenticationToken auth =
                new UsernamePasswordAuthenticationToken(10L, null, Collections.emptyList());
        SecurityContextHolder.getContext().setAuthentication(auth);

        sampleAuction = new Auction();
        sampleAuction.setId(1L);
        sampleAuction.setItemName("BMW 3 Series");
        sampleAuction.setDescription("Luxury Sedan");
        sampleAuction.setStartingPrice(BigDecimal.valueOf(500000.00));
        sampleAuction.setCurrentHighestBid(BigDecimal.valueOf(500000.00));
        sampleAuction.setSellerId(10L);
        sampleAuction.setStartTime(LocalDateTime.now().minusHours(1));
        sampleAuction.setEndTime(LocalDateTime.now().plusHours(2));
        sampleAuction.setStatus(AuctionStatus.UPCOMING);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("Create auction validates starting price and sets seller from auth context")
    void createAuction() {
        AuctionRequest request = new AuctionRequest();
        request.setItemName("BMW 3 Series");
        request.setDescription("Luxury Sedan");
        request.setStartingPrice(BigDecimal.valueOf(500000.00));
        request.setSellerId(10L);
        request.setStartTime(LocalDateTime.now().plusHours(1));
        request.setEndTime(LocalDateTime.now().plusHours(5));

        when(auctionRepository.save(any(Auction.class))).thenAnswer(invocation -> {
            Auction a = invocation.getArgument(0);
            a.setId(1L);
            return a;
        });

        AuctionResponse response = auctionService.createAuction(request);

        assertNotNull(response);
        assertEquals("BMW 3 Series", response.getItemName());
        assertEquals(AuctionStatus.UPCOMING, response.getStatus());
        assertEquals(BigDecimal.valueOf(500000.00), response.getStartingPrice());
        assertEquals(10L, response.getSellerId());
        verify(auctionRepository, times(1)).save(any(Auction.class));
    }

    @Test
    @DisplayName("Create auction rejects end time before start time")
    void createAuctionInvalidTimesRejected() {
        AuctionRequest request = new AuctionRequest();
        request.setItemName("BMW 3 Series");
        request.setStartingPrice(BigDecimal.valueOf(500000.00));
        request.setStartTime(LocalDateTime.now().plusHours(5));
        request.setEndTime(LocalDateTime.now().plusHours(1));

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () ->
                auctionService.createAuction(request)
        );
        assertTrue(ex.getMessage().contains("after start time"));
    }

    @Test
    @DisplayName("Start auction verifies seller ownership and sets status to ACTIVE")
    void startAuction() {
        when(auctionRepository.findById(1L)).thenReturn(Optional.of(sampleAuction));
        when(auctionRepository.save(any(Auction.class))).thenAnswer(invocation -> invocation.getArgument(0));

        AuctionResponse response = auctionService.startAuction(1L);

        assertNotNull(response);
        assertEquals(AuctionStatus.ACTIVE, response.getStatus());
        verify(auctionRepository, times(1)).save(sampleAuction);
    }

    @Test
    @DisplayName("Start auction rejects non-owner")
    void startAuctionUnauthorizedRejected() {
        // Authenticated as user 99L instead of seller 10L
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(99L, null, Collections.emptyList())
        );

        when(auctionRepository.findById(1L)).thenReturn(Optional.of(sampleAuction));

        assertThrows(SecurityException.class, () -> auctionService.startAuction(1L));
        verify(auctionRepository, never()).save(any(Auction.class));
    }

    @Test
    @DisplayName("Close auction sets status to CLOSED and triggers auto payment clearance for winner")
    void closeAuction() {
        sampleAuction.setStatus(AuctionStatus.ACTIVE);
        sampleAuction.setHighestBidder(99L);
        sampleAuction.setCurrentHighestBid(BigDecimal.valueOf(550000.00));

        when(auctionRepository.findById(1L)).thenReturn(Optional.of(sampleAuction));
        when(auctionRepository.save(any(Auction.class))).thenAnswer(invocation -> invocation.getArgument(0));

        AuctionResponse response = auctionService.closeAuction(1L);

        assertNotNull(response);
        assertEquals(AuctionStatus.CLOSED, response.getStatus());
        verify(auctionRepository, times(1)).save(sampleAuction);
        verify(paymentClient, times(1)).createPayment(any(PaymentRequest.class));
    }

    @Test
    @DisplayName("Update highest bid accepts valid bid and increments highest bid")
    void updateHighestBid() {
        sampleAuction.setStatus(AuctionStatus.ACTIVE);
        sampleAuction.setStartTime(LocalDateTime.now().minusHours(1));
        sampleAuction.setEndTime(LocalDateTime.now().plusHours(1));
        when(auctionRepository.findById(1L)).thenReturn(Optional.of(sampleAuction));
        when(auctionRepository.save(any(Auction.class))).thenAnswer(invocation -> invocation.getArgument(0));

        BigDecimal newBid = BigDecimal.valueOf(550000.00);
        AuctionResponse response = auctionService.updateHighestBid(1L, newBid, 99L);

        assertNotNull(response);
        assertEquals(newBid, response.getCurrentHighestBid());
        assertEquals(99L, response.getHighestBidder());
        verify(auctionRepository, times(1)).save(sampleAuction);
    }

    @Test
    @DisplayName("Update highest bid rejects seller self-bidding")
    void rejectSellerSelfBidding() {
        sampleAuction.setStatus(AuctionStatus.ACTIVE);
        sampleAuction.setStartTime(LocalDateTime.now().minusHours(1));
        sampleAuction.setEndTime(LocalDateTime.now().plusHours(1));
        when(auctionRepository.findById(1L)).thenReturn(Optional.of(sampleAuction));

        // Seller 10L attempts to bid on own auction
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class, () ->
                auctionService.updateHighestBid(1L, BigDecimal.valueOf(600000.00), 10L)
        );

        assertTrue(exception.getMessage().contains("Sellers cannot bid on their own auction"));
        verify(auctionRepository, never()).save(any(Auction.class));
    }

    @Test
    @DisplayName("Update highest bid rejects bid on closed auction")
    void rejectBidWhenClosed() {
        sampleAuction.setStatus(AuctionStatus.CLOSED);
        when(auctionRepository.findById(1L)).thenReturn(Optional.of(sampleAuction));

        RuntimeException exception = assertThrows(RuntimeException.class, () ->
                auctionService.updateHighestBid(1L, BigDecimal.valueOf(600000.00), 99L)
        );

        assertTrue(exception.getMessage().contains("Only ACTIVE auctions can receive bids"));
        verify(auctionRepository, never()).save(any(Auction.class));
    }

    @Test
    @DisplayName("Update highest bid rejects lower or equal bid")
    void rejectLowerBid() {
        sampleAuction.setStatus(AuctionStatus.ACTIVE);
        sampleAuction.setCurrentHighestBid(BigDecimal.valueOf(550000.00));
        when(auctionRepository.findById(1L)).thenReturn(Optional.of(sampleAuction));

        RuntimeException exception = assertThrows(RuntimeException.class, () ->
                auctionService.updateHighestBid(1L, BigDecimal.valueOf(500000.00), 99L)
        );

        assertTrue(exception.getMessage().contains("Bid must be higher than current highest bid"));
        verify(auctionRepository, never()).save(any(Auction.class));
    }

    @Test
    @DisplayName("Get auction by ID returns auction response when found")
    void getAuctionByIdFound() {
        when(auctionRepository.findById(1L)).thenReturn(Optional.of(sampleAuction));

        AuctionResponse response = auctionService.getAuctionById(1L);

        assertNotNull(response);
        assertEquals(1L, response.getId());
        assertEquals("BMW 3 Series", response.getItemName());
    }

    @Test
    @DisplayName("Get auction by ID throws ResourceNotFoundException (404) when not found")
    void getAuctionByIdNotFoundThrows404() {
        when(auctionRepository.findById(999L)).thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class, () -> auctionService.getAuctionById(999L));
    }

    @Test
    @DisplayName("Update auction updates permitted fields for authorized seller")
    void updateAuctionSuccess() {
        when(auctionRepository.findById(1L)).thenReturn(Optional.of(sampleAuction));
        when(auctionRepository.save(any(Auction.class))).thenAnswer(invocation -> invocation.getArgument(0));

        AuctionRequest updateReq = new AuctionRequest();
        updateReq.setItemName("BMW 3 Series 2024 Updated");
        updateReq.setDescription("Updated luxury description");
        updateReq.setStartingPrice(BigDecimal.valueOf(520000.00));
        updateReq.setStartTime(LocalDateTime.now().plusHours(1));
        updateReq.setEndTime(LocalDateTime.now().plusHours(6));

        AuctionResponse response = auctionService.updateAuction(1L, updateReq);

        assertNotNull(response);
        assertEquals("BMW 3 Series 2024 Updated", response.getItemName());
        assertEquals("Updated luxury description", response.getDescription());
        assertEquals(BigDecimal.valueOf(520000.00), response.getStartingPrice());
        assertEquals(10L, response.getSellerId());
        verify(auctionRepository, times(1)).save(sampleAuction);
    }

    @Test
    @DisplayName("Update auction allows ADMIN role even if not owner")
    void updateAuctionAdminSuccess() {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(999L, null, List.of(new SimpleGrantedAuthority("ROLE_ADMIN")))
        );

        when(auctionRepository.findById(1L)).thenReturn(Optional.of(sampleAuction));
        when(auctionRepository.save(any(Auction.class))).thenAnswer(invocation -> invocation.getArgument(0));

        AuctionRequest updateReq = new AuctionRequest();
        updateReq.setItemName("Admin Edited Auction");
        updateReq.setDescription("Edited by admin");
        updateReq.setStartingPrice(BigDecimal.valueOf(510000.00));
        updateReq.setStartTime(LocalDateTime.now().plusHours(1));
        updateReq.setEndTime(LocalDateTime.now().plusHours(4));

        AuctionResponse response = auctionService.updateAuction(1L, updateReq);

        assertNotNull(response);
        assertEquals("Admin Edited Auction", response.getItemName());
        verify(auctionRepository, times(1)).save(sampleAuction);
    }

    @Test
    @DisplayName("Update auction rejects non-owner with SecurityException (403)")
    void updateAuctionUnauthorizedRejected() {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(99L, null, Collections.emptyList())
        );
        when(auctionRepository.findById(1L)).thenReturn(Optional.of(sampleAuction));

        AuctionRequest updateReq = new AuctionRequest();
        updateReq.setItemName("Hacked Title");
        updateReq.setStartingPrice(BigDecimal.valueOf(100.00));
        updateReq.setStartTime(LocalDateTime.now().plusHours(1));
        updateReq.setEndTime(LocalDateTime.now().plusHours(4));

        assertThrows(SecurityException.class, () -> auctionService.updateAuction(1L, updateReq));
        verify(auctionRepository, never()).save(any(Auction.class));
    }

    @Test
    @DisplayName("Update auction rejects editing ACTIVE auction")
    void updateAuctionActiveRejected() {
        sampleAuction.setStatus(AuctionStatus.ACTIVE);
        when(auctionRepository.findById(1L)).thenReturn(Optional.of(sampleAuction));

        AuctionRequest updateReq = new AuctionRequest();
        updateReq.setItemName("New Title");
        updateReq.setStartingPrice(BigDecimal.valueOf(500000.00));
        updateReq.setStartTime(LocalDateTime.now().plusHours(1));
        updateReq.setEndTime(LocalDateTime.now().plusHours(4));

        IllegalStateException ex = assertThrows(IllegalStateException.class, () ->
                auctionService.updateAuction(1L, updateReq)
        );
        assertTrue(ex.getMessage().contains("Only UPCOMING"));
        verify(auctionRepository, never()).save(any(Auction.class));
    }

    @Test
    @DisplayName("Update auction rejects editing CLOSED auction")
    void updateAuctionClosedRejected() {
        sampleAuction.setStatus(AuctionStatus.CLOSED);
        when(auctionRepository.findById(1L)).thenReturn(Optional.of(sampleAuction));

        AuctionRequest updateReq = new AuctionRequest();
        updateReq.setItemName("New Title");
        updateReq.setStartingPrice(BigDecimal.valueOf(500000.00));
        updateReq.setStartTime(LocalDateTime.now().plusHours(1));
        updateReq.setEndTime(LocalDateTime.now().plusHours(4));

        assertThrows(IllegalStateException.class, () -> auctionService.updateAuction(1L, updateReq));
        verify(auctionRepository, never()).save(any(Auction.class));
    }

    @Test
    @DisplayName("Delete auction deletes UPCOMING auction for authorized seller")
    void deleteAuctionSuccess() {
        when(auctionRepository.findById(1L)).thenReturn(Optional.of(sampleAuction));

        auctionService.deleteAuction(1L);

        verify(auctionRepository, times(1)).delete(sampleAuction);
    }

    @Test
    @DisplayName("Delete auction allows ADMIN role")
    void deleteAuctionAdminSuccess() {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(999L, null, List.of(new SimpleGrantedAuthority("ROLE_ADMIN")))
        );
        when(auctionRepository.findById(1L)).thenReturn(Optional.of(sampleAuction));

        auctionService.deleteAuction(1L);

        verify(auctionRepository, times(1)).delete(sampleAuction);
    }

    @Test
    @DisplayName("Delete auction rejects non-owner with SecurityException (403)")
    void deleteAuctionUnauthorizedRejected() {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(99L, null, Collections.emptyList())
        );
        when(auctionRepository.findById(1L)).thenReturn(Optional.of(sampleAuction));

        assertThrows(SecurityException.class, () -> auctionService.deleteAuction(1L));
        verify(auctionRepository, never()).delete(any(Auction.class));
    }

    @Test
    @DisplayName("Delete auction rejects deleting ACTIVE auction")
    void deleteAuctionActiveRejected() {
        sampleAuction.setStatus(AuctionStatus.ACTIVE);
        when(auctionRepository.findById(1L)).thenReturn(Optional.of(sampleAuction));

        IllegalStateException ex = assertThrows(IllegalStateException.class, () ->
                auctionService.deleteAuction(1L)
        );
        assertTrue(ex.getMessage().contains("active"));
        verify(auctionRepository, never()).delete(any(Auction.class));
    }

    @Test
    @DisplayName("Delete auction protects auctions with bids or payment records")
    void deleteAuctionWithBidsProtected() {
        sampleAuction.setStatus(AuctionStatus.CLOSED);
        sampleAuction.setHighestBidder(42L);
        sampleAuction.setCurrentHighestBid(BigDecimal.valueOf(600000.00));
        when(auctionRepository.findById(1L)).thenReturn(Optional.of(sampleAuction));

        IllegalStateException ex = assertThrows(IllegalStateException.class, () ->
                auctionService.deleteAuction(1L)
        );
        assertTrue(ex.getMessage().contains("bids"));
        verify(auctionRepository, never()).delete(any(Auction.class));
    }

    @Test
    @DisplayName("Delete auction throws ResourceNotFoundException (404) for missing auction ID")
    void deleteAuctionNotFoundThrows404() {
        when(auctionRepository.findById(999L)).thenReturn(Optional.empty());

        assertThrows(ResourceNotFoundException.class, () -> auctionService.deleteAuction(999L));
        verify(auctionRepository, never()).delete(any(Auction.class));
    }

    @Test
    @DisplayName("Update highest bid rejects bid before auction start time")
    void rejectBidBeforeStartTime() {
        sampleAuction.setStatus(AuctionStatus.ACTIVE);
        sampleAuction.setStartTime(LocalDateTime.now().plusHours(1));
        sampleAuction.setEndTime(LocalDateTime.now().plusHours(3));
        when(auctionRepository.findById(1L)).thenReturn(Optional.of(sampleAuction));

        IllegalStateException ex = assertThrows(IllegalStateException.class, () ->
                auctionService.updateHighestBid(1L, BigDecimal.valueOf(550000.00), 99L)
        );
        assertTrue(ex.getMessage().contains("not started"));
        verify(auctionRepository, never()).save(any(Auction.class));
    }

    @Test
    @DisplayName("Update highest bid rejects bid after auction end time")
    void rejectBidAfterEndTime() {
        sampleAuction.setStatus(AuctionStatus.ACTIVE);
        sampleAuction.setStartTime(LocalDateTime.now().minusHours(3));
        sampleAuction.setEndTime(LocalDateTime.now().minusMinutes(1));
        when(auctionRepository.findById(1L)).thenReturn(Optional.of(sampleAuction));

        IllegalStateException ex = assertThrows(IllegalStateException.class, () ->
                auctionService.updateHighestBid(1L, BigDecimal.valueOf(550000.00), 99L)
        );
        assertTrue(ex.getMessage().contains("already closed"));
        verify(auctionRepository, never()).save(any(Auction.class));
    }

    @Test
    @DisplayName("Start auction rejects UPCOMING auction whose endTime has already passed")
    void startAuctionExpiredRejected() {
        sampleAuction.setEndTime(LocalDateTime.now().minusMinutes(5));
        when(auctionRepository.findById(1L)).thenReturn(Optional.of(sampleAuction));

        IllegalStateException ex = assertThrows(IllegalStateException.class, () ->
                auctionService.startAuction(1L)
        );
        assertTrue(ex.getMessage().contains("end time"));
        verify(auctionRepository, never()).save(any(Auction.class));
    }

    @Test
    @DisplayName("Duplicate closeAuction is idempotent and does not invoke PaymentClient twice")
    void closeAuctionIdempotentPreventsDuplicatePayment() {
        sampleAuction.setStatus(AuctionStatus.ACTIVE);
        sampleAuction.setHighestBidder(99L);
        sampleAuction.setCurrentHighestBid(BigDecimal.valueOf(550000.00));

        when(auctionRepository.findById(1L)).thenReturn(Optional.of(sampleAuction));
        when(auctionRepository.save(any(Auction.class))).thenAnswer(invocation -> invocation.getArgument(0));

        AuctionResponse firstClose = auctionService.closeAuction(1L);
        AuctionResponse secondClose = auctionService.closeAuction(1L);

        assertEquals(AuctionStatus.CLOSED, firstClose.getStatus());
        assertEquals(AuctionStatus.CLOSED, secondClose.getStatus());
        verify(auctionRepository, times(1)).save(sampleAuction);
        verify(paymentClient, times(1)).createPayment(any(PaymentRequest.class));
    }

    @Test
    @DisplayName("Scheduled auto-close closes expired ACTIVE auctions without closing prematurely")
    void scheduledCloseExpiredAuctions() {
        Auction expiredAuction = new Auction();
        expiredAuction.setId(11L);
        expiredAuction.setItemName("Expired Item");
        expiredAuction.setStartingPrice(BigDecimal.valueOf(1000.00));
        expiredAuction.setCurrentHighestBid(BigDecimal.valueOf(2500.00));
        expiredAuction.setHighestBidder(44L);
        expiredAuction.setSellerId(10L);
        expiredAuction.setStartTime(LocalDateTime.now().minusHours(2));
        expiredAuction.setEndTime(LocalDateTime.now().minusSeconds(10));
        expiredAuction.setStatus(AuctionStatus.ACTIVE);

        when(auctionRepository.findByStatusAndEndTimeLessThanEqual(eq(AuctionStatus.ACTIVE), any(LocalDateTime.class)))
                .thenReturn(List.of(expiredAuction));
        when(auctionRepository.save(any(Auction.class))).thenAnswer(invocation -> invocation.getArgument(0));

        auctionService.closeExpiredAuctions();

        assertEquals(AuctionStatus.CLOSED, expiredAuction.getStatus());
        verify(auctionRepository, times(1)).save(expiredAuction);
        verify(paymentClient, times(1)).createPayment(any(PaymentRequest.class));
    }

    @Test
    @DisplayName("Get auctions by seller rejects another bidder while allowing owner and ADMIN")
    void getAuctionsBySellerOwnershipEnforced() {
        when(auctionRepository.findBySellerId(10L)).thenReturn(List.of(sampleAuction));

        // Owner 10L allowed
        assertEquals(1, auctionService.getAuctionsBySeller(10L).size());

        // Another user 99L rejected
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(99L, null, List.of(new SimpleGrantedAuthority("ROLE_BIDDER")))
        );
        assertThrows(SecurityException.class, () -> auctionService.getAuctionsBySeller(10L));

        // ADMIN allowed
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(1L, null, List.of(new SimpleGrantedAuthority("ROLE_ADMIN")))
        );
        assertEquals(1, auctionService.getAuctionsBySeller(10L).size());
    }

    @Test
    @DisplayName("Concurrent bidding propagates OptimisticLockingFailureException to prevent lost updates")
    void concurrentBiddingOptimisticLocking() throws Exception {
        sampleAuction.setStatus(AuctionStatus.ACTIVE);
        sampleAuction.setStartTime(LocalDateTime.now().minusHours(1));
        sampleAuction.setEndTime(LocalDateTime.now().plusHours(1));
        sampleAuction.setVersion(1L);

        when(auctionRepository.findById(1L)).thenReturn(Optional.of(sampleAuction));
        AtomicInteger saveCalls = new AtomicInteger(0);
        when(auctionRepository.save(any(Auction.class))).thenAnswer(invocation -> {
            if (saveCalls.incrementAndGet() == 1) {
                return invocation.getArgument(0);
            }
            throw new OptimisticLockingFailureException("Row was updated by another transaction");
        });

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);

        Future<Boolean> t1 = pool.submit(() -> {
            ready.countDown();
            start.await();
            try {
                auctionService.updateHighestBid(1L, BigDecimal.valueOf(550000.00), 21L);
                return true;
            } catch (OptimisticLockingFailureException e) {
                return false;
            }
        });
        Future<Boolean> t2 = pool.submit(() -> {
            ready.countDown();
            start.await();
            try {
                auctionService.updateHighestBid(1L, BigDecimal.valueOf(560000.00), 22L);
                return true;
            } catch (OptimisticLockingFailureException e) {
                return false;
            }
        });

        ready.await();
        start.countDown();

        boolean r1 = t1.get();
        boolean r2 = t2.get();
        pool.shutdown();

        assertTrue(r1 ^ r2, "Exactly one concurrent bid should win while the losing thread sees optimistic lock conflict");
    }

    @Test
    @DisplayName("Scheduled auto-start activates due UPCOMING auctions and skips CLOSED or non-due auctions")
    void scheduledActivateAuctions() {
        Auction dueUpcoming = new Auction();
        dueUpcoming.setId(21L);
        dueUpcoming.setStatus(AuctionStatus.UPCOMING);
        dueUpcoming.setStartTime(LocalDateTime.now().minusMinutes(1));
        dueUpcoming.setEndTime(LocalDateTime.now().plusHours(1));

        Auction alreadyActive = new Auction();
        alreadyActive.setId(22L);
        alreadyActive.setStatus(AuctionStatus.ACTIVE);
        alreadyActive.setStartTime(LocalDateTime.now().minusMinutes(5));
        alreadyActive.setEndTime(LocalDateTime.now().plusHours(1));

        Auction closedAuction = new Auction();
        closedAuction.setId(23L);
        closedAuction.setStatus(AuctionStatus.CLOSED);
        closedAuction.setStartTime(LocalDateTime.now().minusMinutes(10));
        closedAuction.setEndTime(LocalDateTime.now().plusHours(1));

        when(auctionRepository.findByStatusAndStartTimeLessThanEqualAndEndTimeGreaterThan(
                eq(AuctionStatus.UPCOMING), any(LocalDateTime.class), any(LocalDateTime.class)))
                .thenReturn(List.of(dueUpcoming, alreadyActive, closedAuction));
        when(auctionRepository.save(any(Auction.class))).thenAnswer(invocation -> invocation.getArgument(0));

        auctionService.activateScheduledAuctions();

        assertEquals(AuctionStatus.ACTIVE, dueUpcoming.getStatus());
        assertEquals(AuctionStatus.CLOSED, closedAuction.getStatus());
        verify(auctionRepository, times(1)).save(dueUpcoming);
        verify(auctionRepository, never()).save(alreadyActive);
        verify(auctionRepository, never()).save(closedAuction);
    }

    @Test
    @DisplayName("Minimum ₹1,000 bid increment: +999.99 is rejected while +1000.00 is accepted")
    void minimumBidIncrementBoundaries() {
        sampleAuction.setStatus(AuctionStatus.ACTIVE);
        sampleAuction.setCurrentHighestBid(new BigDecimal("500000.00"));
        sampleAuction.setStartTime(LocalDateTime.now().minusHours(1));
        sampleAuction.setEndTime(LocalDateTime.now().plusHours(1));
        when(auctionRepository.findById(1L)).thenReturn(Optional.of(sampleAuction));
        when(auctionRepository.save(any(Auction.class))).thenAnswer(invocation -> invocation.getArgument(0));

        IllegalArgumentException belowMin = assertThrows(IllegalArgumentException.class, () ->
                auctionService.updateHighestBid(1L, new BigDecimal("500999.99"), 99L)
        );
        assertTrue(belowMin.getMessage().contains("1,000"));

        AuctionResponse atBoundary = auctionService.updateHighestBid(1L, new BigDecimal("501000.00"), 99L);
        assertEquals(new BigDecimal("501000.00"), atBoundary.getCurrentHighestBid());
        assertEquals(99L, atBoundary.getHighestBidder());
    }

    @Test
    @DisplayName("Saga revertHighestBid restores prior bid only if not superseded by newer bid")
    void revertHighestBidSagaBehavior() {
        sampleAuction.setStatus(AuctionStatus.ACTIVE);
        sampleAuction.setStartingPrice(new BigDecimal("500000.00"));
        sampleAuction.setCurrentHighestBid(new BigDecimal("550000.00"));
        sampleAuction.setHighestBidder(42L);
        when(auctionRepository.findById(1L)).thenReturn(Optional.of(sampleAuction));
        when(auctionRepository.save(any(Auction.class))).thenAnswer(invocation -> invocation.getArgument(0));

        AuctionResponse reverted = auctionService.revertHighestBid(
                1L, new BigDecimal("550000.00"), 42L, new BigDecimal("520000.00"), 21L);
        assertEquals(new BigDecimal("520000.00"), reverted.getCurrentHighestBid());
        assertEquals(21L, reverted.getHighestBidder());

        // Attempting to revert an older superseded bid must NOT overwrite current highest bid
        AuctionResponse skipped = auctionService.revertHighestBid(
                1L, new BigDecimal("510000.00"), 11L, new BigDecimal("500000.00"), null);
        assertEquals(new BigDecimal("520000.00"), skipped.getCurrentHighestBid());
        assertEquals(21L, skipped.getHighestBidder());
    }
}
