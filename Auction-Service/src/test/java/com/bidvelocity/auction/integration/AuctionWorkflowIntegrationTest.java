package com.bidvelocity.auction.integration;

import com.bidvelocity.auction.client.PaymentClient;
import com.bidvelocity.auction.dto.AuctionRequest;
import com.bidvelocity.auction.dto.AuctionResponse;
import com.bidvelocity.auction.entity.Auction;
import com.bidvelocity.auction.entity.AuctionStatus;
import com.bidvelocity.auction.repository.AuctionRepository;
import com.bidvelocity.auction.service.AuctionService;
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
public class AuctionWorkflowIntegrationTest {

    @Mock
    private AuctionRepository auctionRepository;

    @Mock
    private PaymentClient paymentClient;

    @InjectMocks
    private AuctionService auctionService;

    @BeforeEach
    void setUp() {
        UsernamePasswordAuthenticationToken auth =
                new UsernamePasswordAuthenticationToken(5L, null, Collections.emptyList());
        SecurityContextHolder.getContext().setAuthentication(auth);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("Complete Auction to Clearance Workflow: Create -> Start -> Place Bids -> Close -> Determine Winner")
    void testCompleteAuctionClearanceWorkflow() {
        // Step 1: Create Auction
        Auction auction = new Auction();
        auction.setId(101L);
        auction.setItemName("BMW 3 Series");
        auction.setDescription("Luxury German Sedan in pristine condition");
        auction.setStartingPrice(BigDecimal.valueOf(500000.00));
        auction.setCurrentHighestBid(BigDecimal.valueOf(500000.00));
        auction.setHighestBidder(null);
        auction.setSellerId(5L);
        auction.setStartTime(LocalDateTime.now().minusHours(1));
        auction.setEndTime(LocalDateTime.now().plusHours(2));
        auction.setStatus(AuctionStatus.UPCOMING);

        when(auctionRepository.save(any(Auction.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(auctionRepository.findById(101L)).thenReturn(Optional.of(auction));

        AuctionRequest createRequest = new AuctionRequest();
        createRequest.setItemName("BMW 3 Series");
        createRequest.setDescription("Luxury German Sedan in pristine condition");
        createRequest.setStartingPrice(BigDecimal.valueOf(500000.00));
        createRequest.setSellerId(5L);
        createRequest.setStartTime(auction.getStartTime());
        createRequest.setEndTime(auction.getEndTime());

        AuctionResponse createdResponse = auctionService.createAuction(createRequest);
        assertNotNull(createdResponse);
        assertEquals(AuctionStatus.UPCOMING, createdResponse.getStatus());
        assertEquals(BigDecimal.valueOf(500000.00), createdResponse.getStartingPrice());

        // Step 2: Start Auction
        AuctionResponse startedResponse = auctionService.startAuction(101L);
        assertNotNull(startedResponse);
        assertEquals(AuctionStatus.ACTIVE, startedResponse.getStatus());

        // Step 3: Place First Valid Bid (Bidder 21 bids 520,000)
        BigDecimal firstBidAmount = BigDecimal.valueOf(520000.00);
        AuctionResponse firstBidResponse = auctionService.updateHighestBid(101L, firstBidAmount, 21L);
        assertNotNull(firstBidResponse);
        assertEquals(firstBidAmount, firstBidResponse.getCurrentHighestBid());
        assertEquals(21L, firstBidResponse.getHighestBidder());

        // Step 4: Place Higher Bid (Bidder 42 bids 550,000)
        BigDecimal higherBidAmount = BigDecimal.valueOf(550000.00);
        AuctionResponse higherBidResponse = auctionService.updateHighestBid(101L, higherBidAmount, 42L);
        assertNotNull(higherBidResponse);
        assertEquals(higherBidAmount, higherBidResponse.getCurrentHighestBid());
        assertEquals(42L, higherBidResponse.getHighestBidder());

        // Step 5: Close Auction
        AuctionResponse closedResponse = auctionService.closeAuction(101L);
        assertNotNull(closedResponse);
        assertEquals(AuctionStatus.CLOSED, closedResponse.getStatus());

        // Step 6: Determine Winner & Clearance Details
        assertEquals(42L, closedResponse.getHighestBidder(), "Winner must be the highest bidder (Bidder 42)");
        assertEquals(BigDecimal.valueOf(550000.00), closedResponse.getCurrentHighestBid(), "Winning clearance amount must be 550,000.00");
    }
}
