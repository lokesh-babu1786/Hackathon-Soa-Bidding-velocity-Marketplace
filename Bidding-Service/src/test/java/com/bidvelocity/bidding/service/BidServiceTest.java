package com.bidvelocity.bidding.service;

import com.bidvelocity.bidding.client.AuctionClient;
import com.bidvelocity.bidding.dto.AuctionResponse;
import com.bidvelocity.bidding.dto.BidRequest;
import com.bidvelocity.bidding.dto.BidResponse;
import com.bidvelocity.bidding.entity.Bid;
import com.bidvelocity.bidding.repository.BidRepository;
import feign.FeignException;
import feign.Request;
import feign.Response;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class BidServiceTest {

    @Mock
    private BidRepository bidRepository;

    @Mock
    private AuctionClient auctionClient;

    @InjectMocks
    private BidService bidService;

    private BidRequest sampleRequest;
    private AuctionResponse sampleAuction;

    @BeforeEach
    void setUp() {
        sampleRequest = new BidRequest();
        sampleRequest.setAuctionId(1L);
        sampleRequest.setBidderId(2L);
        sampleRequest.setAmount(BigDecimal.valueOf(550000.00));

        sampleAuction = new AuctionResponse();
        sampleAuction.setId(1L);
        sampleAuction.setSellerId(10L);
        sampleAuction.setCurrentHighestBid(BigDecimal.valueOf(500000.00));
        sampleAuction.setStatus("ACTIVE");
    }

    private FeignException createFeignException(int status, String message) {
        Request request = Request.create(
                Request.HttpMethod.PUT,
                "/auctions/1/highest-bid",
                Collections.emptyMap(),
                null,
                StandardCharsets.UTF_8,
                null
        );
        String body = "{\"error\":\"" + message + "\"}";
        return FeignException.errorStatus(
                "updateHighestBid",
                Response.builder()
                        .status(status)
                        .reason("Error")
                        .request(request)
                        .headers(Collections.emptyMap())
                        .body(body, StandardCharsets.UTF_8)
                        .build()
        );
    }

    @Test
    @DisplayName("Valid bid updates auction and persists bid")
    void validBid() {
        when(auctionClient.getAuction(1L)).thenReturn(sampleAuction);
        when(auctionClient.updateHighestBid(eq(1L), eq(BigDecimal.valueOf(550000.00)), eq(2L)))
                .thenReturn(sampleAuction);

        when(bidRepository.save(any(Bid.class))).thenAnswer(invocation -> {
            Bid b = invocation.getArgument(0);
            b.setId(100L);
            return b;
        });

        BidResponse result = bidService.placeBid(sampleRequest);

        assertNotNull(result);
        assertEquals(1L, result.getAuctionId());
        assertEquals(2L, result.getBidderId());
        assertEquals(BigDecimal.valueOf(550000.00), result.getAmount());
        assertEquals("VALID", result.getStatus());
        verify(auctionClient, times(1)).getAuction(1L);
        verify(auctionClient, times(1)).updateHighestBid(1L, BigDecimal.valueOf(550000.00), 2L);
        verify(bidRepository, times(1)).save(any(Bid.class));
    }

    @Test
    @DisplayName("Seller self-bidding is rejected in Bidding-Service")
    void sellerSelfBiddingRejected() {
        // Bidder 10L is the seller of sampleAuction
        sampleRequest.setBidderId(10L);
        when(auctionClient.getAuction(1L)).thenReturn(sampleAuction);

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () ->
                bidService.placeBid(sampleRequest)
        );

        assertTrue(ex.getMessage().contains("Sellers cannot bid on their own auction"));
        verify(auctionClient, never()).updateHighestBid(any(), any(), any());
        verify(bidRepository, never()).save(any(Bid.class));
    }

    @Test
    @DisplayName("Lower bid rejected by Auction-Service and propagated")
    void lowerBidRejected() {
        when(auctionClient.getAuction(1L)).thenReturn(sampleAuction);
        when(auctionClient.updateHighestBid(eq(1L), any(BigDecimal.class), eq(2L)))
                .thenThrow(createFeignException(400, "Bid must be higher than current highest bid"));

        FeignException exception = assertThrows(FeignException.class, () ->
                bidService.placeBid(sampleRequest)
        );

        assertTrue(exception.getMessage().contains("Bid must be higher than current highest bid"));
        verify(bidRepository, never()).save(any(Bid.class));
    }

    @Test
    @DisplayName("Closed auction rejected by Auction-Service")
    void closedAuctionRejected() {
        when(auctionClient.getAuction(1L)).thenReturn(sampleAuction);
        when(auctionClient.updateHighestBid(eq(1L), any(BigDecimal.class), eq(2L)))
                .thenThrow(createFeignException(400, "Only ACTIVE auctions can receive bids"));

        FeignException exception = assertThrows(FeignException.class, () ->
                bidService.placeBid(sampleRequest)
        );

        assertTrue(exception.getMessage().contains("Only ACTIVE auctions can receive bids"));
        verify(bidRepository, never()).save(any(Bid.class));
    }

    @Test
    @DisplayName("Non-existent auction rejected")
    void invalidAuctionRejected() {
        sampleRequest.setAuctionId(999L);
        when(auctionClient.getAuction(999L))
                .thenThrow(createFeignException(404, "Auction not found with id: 999"));

        FeignException exception = assertThrows(FeignException.class, () ->
                bidService.placeBid(sampleRequest)
        );

        assertTrue(exception.getMessage().contains("Auction not found"));
        verify(auctionClient, never()).updateHighestBid(any(), any(), any());
        verify(bidRepository, never()).save(any(Bid.class));
    }
}
