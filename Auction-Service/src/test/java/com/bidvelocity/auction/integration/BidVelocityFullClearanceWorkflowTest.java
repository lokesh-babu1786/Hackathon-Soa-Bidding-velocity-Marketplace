package com.bidvelocity.auction.integration;

import com.bidvelocity.auction.client.PaymentClient;
import com.bidvelocity.auction.dto.AuctionRequest;
import com.bidvelocity.auction.dto.AuctionResponse;
import com.bidvelocity.auction.dto.PaymentRequest;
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
public class BidVelocityFullClearanceWorkflowTest {

    @Mock
    private AuctionRepository auctionRepository;

    @Mock
    private PaymentClient paymentClient;

    @InjectMocks
    private AuctionService auctionService;

    @BeforeEach
    void setUp() {
        UsernamePasswordAuthenticationToken auth =
                new UsernamePasswordAuthenticationToken(10L, null, Collections.emptyList());
        SecurityContextHolder.getContext().setAuthentication(auth);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("Phase 17 Full Clearance Workflow: Create -> Start -> Bid -> Higher Bid -> Reject Lower Bid -> Close -> Winner Clearance -> Auto Payment Clearance")
    void testEndToEndAuctionAndPaymentClearanceFlow() {
        Long auctionId = 501L;
        Long sellerId = 10L;
        Long bidder1Id = 201L;
        Long bidder2Id = 302L;
        BigDecimal startingPrice = BigDecimal.valueOf(500000.00);

        Auction auction = new Auction();
        auction.setId(auctionId);
        auction.setItemName("BMW 3 Series");
        auction.setDescription("Pristine Sedan");
        auction.setStartingPrice(startingPrice);
        auction.setCurrentHighestBid(startingPrice);
        auction.setHighestBidder(null);
        auction.setSellerId(sellerId);
        auction.setStartTime(LocalDateTime.now().minusHours(1));
        auction.setEndTime(LocalDateTime.now().plusHours(2));
        auction.setStatus(AuctionStatus.UPCOMING);

        when(auctionRepository.save(any(Auction.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(auctionRepository.findById(auctionId)).thenReturn(Optional.of(auction));

        // 1. Create Auction
        AuctionRequest createReq = new AuctionRequest();
        createReq.setItemName("BMW 3 Series");
        createReq.setDescription("Pristine Sedan");
        createReq.setStartingPrice(startingPrice);
        createReq.setSellerId(sellerId);
        createReq.setStartTime(auction.getStartTime());
        createReq.setEndTime(auction.getEndTime());

        AuctionResponse created = auctionService.createAuction(createReq);
        assertEquals(AuctionStatus.UPCOMING, created.getStatus());

        // 2. Start Auction
        AuctionResponse started = auctionService.startAuction(auctionId);
        assertEquals(AuctionStatus.ACTIVE, started.getStatus());

        // 3. Place First Bid (Bidder 1: 520,000)
        BigDecimal bid1Amount = BigDecimal.valueOf(520000.00);
        AuctionResponse bid1Resp = auctionService.updateHighestBid(auctionId, bid1Amount, bidder1Id);
        assertEquals(bid1Amount, bid1Resp.getCurrentHighestBid());
        assertEquals(bidder1Id, bid1Resp.getHighestBidder());

        // 4. Place Higher Bid (Bidder 2: 550,000)
        BigDecimal bid2Amount = BigDecimal.valueOf(550000.00);
        AuctionResponse bid2Resp = auctionService.updateHighestBid(auctionId, bid2Amount, bidder2Id);
        assertEquals(bid2Amount, bid2Resp.getCurrentHighestBid());
        assertEquals(bidder2Id, bid2Resp.getHighestBidder());

        // 5. Attempt Lower Bid (Bidder 1 tries 530,000 -> must be rejected)
        assertThrows(RuntimeException.class, () ->
                auctionService.updateHighestBid(auctionId, BigDecimal.valueOf(530000.00), bidder1Id)
        );

        // 6. Close Auction
        AuctionResponse closed = auctionService.closeAuction(auctionId);
        assertEquals(AuctionStatus.CLOSED, closed.getStatus());

        // 7. Verify Winner Determination
        Long winnerId = closed.getHighestBidder();
        BigDecimal clearanceAmount = closed.getCurrentHighestBid();
        assertEquals(bidder2Id, winnerId, "Bidder 2 must be the winning bidder");
        assertEquals(BigDecimal.valueOf(550000.00), clearanceAmount, "Clearing price must be 550,000.00");

        // 8. Auto Payment Clearance Step Invoked for Winner
        verify(paymentClient, times(1)).createPayment(any(PaymentRequest.class));
    }
}
