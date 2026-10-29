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
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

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
}
