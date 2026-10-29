package com.bidvelocity.auction.service;

import com.bidvelocity.auction.client.PaymentClient;
import com.bidvelocity.auction.dto.AuctionRequest;
import com.bidvelocity.auction.dto.AuctionResponse;
import com.bidvelocity.auction.dto.PaymentRequest;
import com.bidvelocity.auction.entity.Auction;
import com.bidvelocity.auction.entity.AuctionStatus;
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
import org.springframework.security.core.context.SecurityContextHolder;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Collections;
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
}
