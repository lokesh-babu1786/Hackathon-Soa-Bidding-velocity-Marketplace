package com.bidvelocity.bidding.service;

import com.bidvelocity.bidding.client.AuctionClient;
import com.bidvelocity.bidding.dto.AuctionResponse;
import com.bidvelocity.bidding.dto.BidRequest;
import com.bidvelocity.bidding.dto.BidResponse;
import com.bidvelocity.bidding.entity.Bid;
import com.bidvelocity.bidding.entity.BidCompensationOutbox;
import com.bidvelocity.bidding.repository.BidCompensationOutboxRepository;
import com.bidvelocity.bidding.repository.BidRepository;
import com.bidvelocity.bidding.security.JwtService;
import feign.FeignException;
import feign.Request;
import feign.Response;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;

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

    @Mock
    private BidCompensationOutboxRepository outboxRepository;

    @InjectMocks
    private BidService bidService;

    private BidRequest sampleRequest;
    private AuctionResponse sampleAuction;

    @BeforeEach
    void setUp() {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(2L, null, List.of(new SimpleGrantedAuthority("ROLE_BIDDER")))
        );

        sampleRequest = new BidRequest();
        sampleRequest.setAuctionId(1L);
        sampleRequest.setBidderId(2L);
        sampleRequest.setAmount(BigDecimal.valueOf(550000.00));

        sampleAuction = new AuctionResponse();
        sampleAuction.setId(1L);
        sampleAuction.setSellerId(10L);
        sampleAuction.setCurrentHighestBid(BigDecimal.valueOf(500000.00));
        sampleAuction.setStartTime(LocalDateTime.now().minusHours(1));
        sampleAuction.setEndTime(LocalDateTime.now().plusHours(2));
        sampleAuction.setStatus("ACTIVE");
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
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
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(10L, null, List.of(new SimpleGrantedAuthority("ROLE_BIDDER")))
        );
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
    @DisplayName("SELLER role is forbidden from placing bids")
    void sellerRoleRejectedFromBidding() {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(2L, null, List.of(new SimpleGrantedAuthority("ROLE_SELLER")))
        );

        assertThrows(SecurityException.class, () -> bidService.placeBid(sampleRequest));
        verify(auctionClient, never()).getAuction(any());
        verify(bidRepository, never()).save(any(Bid.class));
    }

    @Test
    @DisplayName("Bid before auction start time is rejected")
    void bidBeforeStartRejected() {
        sampleAuction.setStartTime(LocalDateTime.now().plusHours(1));
        when(auctionClient.getAuction(1L)).thenReturn(sampleAuction);

        IllegalStateException ex = assertThrows(IllegalStateException.class, () ->
                bidService.placeBid(sampleRequest)
        );
        assertTrue(ex.getMessage().contains("not started"));
        verify(auctionClient, never()).updateHighestBid(any(), any(), any());
    }

    @Test
    @DisplayName("Bid after auction end time is rejected")
    void bidAfterEndRejected() {
        sampleAuction.setEndTime(LocalDateTime.now().minusMinutes(5));
        when(auctionClient.getAuction(1L)).thenReturn(sampleAuction);

        IllegalStateException ex = assertThrows(IllegalStateException.class, () ->
                bidService.placeBid(sampleRequest)
        );
        assertTrue(ex.getMessage().contains("already closed"));
        verify(auctionClient, never()).updateHighestBid(any(), any(), any());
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
    @DisplayName("Closed auction rejected by Bidding-Service")
    void closedAuctionRejected() {
        sampleAuction.setStatus("CLOSED");
        when(auctionClient.getAuction(1L)).thenReturn(sampleAuction);

        IllegalStateException exception = assertThrows(IllegalStateException.class, () ->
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

    @Test
    @DisplayName("Bidder can view own bid history; another bidder is rejected with 403; ADMIN allowed")
    void getBidsByBidderOwnershipEnforced() {
        Bid bid = new Bid();
        bid.setId(5L);
        bid.setAuctionId(1L);
        bid.setBidderId(2L);
        bid.setAmount(BigDecimal.valueOf(550000.00));
        bid.setStatus("VALID");
        when(bidRepository.findByBidderId(2L)).thenReturn(List.of(bid));

        // Own history allowed
        assertEquals(1, bidService.getBidsByBidder(2L).size());

        // Another bidder 3L cannot view bidder 2L history
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(3L, null, List.of(new SimpleGrantedAuthority("ROLE_BIDDER")))
        );
        assertThrows(SecurityException.class, () -> bidService.getBidsByBidder(2L));

        // ADMIN can view bidder 2L history
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(999L, null, List.of(new SimpleGrantedAuthority("ROLE_ADMIN")))
        );
        assertEquals(1, bidService.getBidsByBidder(2L).size());
    }

    @Test
    @DisplayName("Bidding-Service JwtService rejects tokens without expiration claim")
    void jwtWithoutExpirationRejected() {
        JwtService jwtService = new JwtService();
        String secret = "BidVelocitySecretKeyForJwtAuthentication2026VerySecure";
        ReflectionTestUtils.setField(jwtService, "secret", secret);
        String noExpToken = Jwts.builder()
                .subject("bidder2")
                .claim("userId", 2L)
                .claim("role", "BIDDER")
                .signWith(Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8)))
                .compact();

        assertFalse(jwtService.isTokenValid(noExpToken));
    }

    @Test
    @DisplayName("Lower or equal bid rejected before calling AuctionClient updateHighestBid")
    void lowerBidRejectedLocally() {
        sampleRequest.setAmount(BigDecimal.valueOf(500000.00));
        when(auctionClient.getAuction(1L)).thenReturn(sampleAuction);

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () ->
                bidService.placeBid(sampleRequest)
        );
        assertTrue(ex.getMessage().contains("higher than current highest bid"));
        verify(auctionClient, never()).updateHighestBid(any(), any(), any());
        verify(bidRepository, never()).save(any(Bid.class));
    }

    @Test
    @DisplayName("Only ADMIN can retrieve all marketplace bids")
    void getAllBidsForAdminEnforced() {
        Bid bid = new Bid();
        bid.setId(1L);
        bid.setAuctionId(1L);
        bid.setBidderId(2L);
        bid.setAmount(BigDecimal.valueOf(550000.00));
        bid.setStatus("VALID");
        when(bidRepository.findAll()).thenReturn(List.of(bid));

        // BIDDER rejected
        assertThrows(SecurityException.class, () -> bidService.getAllBidsForAdmin());

        // ADMIN allowed
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(999L, null, List.of(new SimpleGrantedAuthority("ROLE_ADMIN")))
        );
        assertEquals(1, bidService.getAllBidsForAdmin().size());
    }

    @Test
    @DisplayName("Minimum ₹1,000 increment boundary: +999.99 rejected locally, +1000.00 accepted")
    void minimumIncrementBoundaryValues() {
        when(auctionClient.getAuction(1L)).thenReturn(sampleAuction);

        // +999.99 rejected locally
        sampleRequest.setAmount(new BigDecimal("500999.99"));
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () ->
                bidService.placeBid(sampleRequest)
        );
        assertTrue(ex.getMessage().contains("1,000"));
        verify(auctionClient, never()).updateHighestBid(any(), any(), any());

        // Exact +1000.00 accepted
        sampleRequest.setAmount(new BigDecimal("501000.00"));
        when(auctionClient.updateHighestBid(eq(1L), eq(new BigDecimal("501000.00")), eq(2L)))
                .thenReturn(sampleAuction);
        when(bidRepository.save(any(Bid.class))).thenAnswer(inv -> {
            Bid b = inv.getArgument(0);
            b.setId(200L);
            return b;
        });

        BidResponse accepted = bidService.placeBid(sampleRequest);
        assertEquals(new BigDecimal("501000.00"), accepted.getAmount());
    }

    @Test
    @DisplayName("DB failure after Auction-Service update triggers immediate Saga revertHighestBid compensation")
    void bidPersistenceFailureTriggersSagaCompensation() {
        sampleAuction.setHighestBidder(1L);
        when(auctionClient.getAuction(1L)).thenReturn(sampleAuction);
        when(auctionClient.updateHighestBid(1L, new BigDecimal("550000.00"), 2L)).thenReturn(sampleAuction);
        when(bidRepository.save(any(Bid.class)))
                .thenThrow(new DataAccessResourceFailureException("Simulated DB outage"));

        assertThrows(DataAccessResourceFailureException.class, () -> bidService.placeBid(sampleRequest));

        verify(auctionClient, times(1)).revertHighestBid(
                1L,
                new BigDecimal("550000.00"),
                2L,
                new BigDecimal("500000.00"),
                1L
        );
        verify(outboxRepository, never()).save(any(BidCompensationOutbox.class));
    }

    @Test
    @DisplayName("Failed immediate compensation persists PENDING BidCompensationOutbox event and scheduler retries it")
    void compensationFailureUsesOutboxAndSchedulerCompletes() {
        sampleAuction.setHighestBidder(1L);
        when(auctionClient.getAuction(1L)).thenReturn(sampleAuction);
        when(auctionClient.updateHighestBid(1L, new BigDecimal("550000.00"), 2L)).thenReturn(sampleAuction);
        when(bidRepository.save(any(Bid.class)))
                .thenThrow(new DataAccessResourceFailureException("Simulated DB outage"));
        when(auctionClient.revertHighestBid(any(), any(), any(), any(), any()))
                .thenThrow(new RuntimeException("Auction-Service temporarily unreachable"));

        assertThrows(DataAccessResourceFailureException.class, () -> bidService.placeBid(sampleRequest));
        verify(outboxRepository, times(1)).save(any(BidCompensationOutbox.class));

        // Now verify scheduler processes PENDING event when Auction-Service recovers
        BidCompensationOutbox pending = new BidCompensationOutbox();
        pending.setId(1L);
        pending.setAuctionId(1L);
        pending.setExpectedAmount(new BigDecimal("550000.00"));
        pending.setExpectedBidderId(2L);
        pending.setPreviousAmount(new BigDecimal("500000.00"));
        pending.setPreviousBidderId(1L);
        pending.setStatus("PENDING");

        reset(auctionClient);
        when(outboxRepository.findByStatusOrderByCreatedAtAsc("PENDING")).thenReturn(List.of(pending));
        BidCompensationScheduler scheduler = new BidCompensationScheduler(outboxRepository, auctionClient);
        scheduler.processPendingCompensations();

        assertEquals("COMPLETED", pending.getStatus());
        verify(auctionClient, times(1)).revertHighestBid(
                1L, new BigDecimal("550000.00"), 2L, new BigDecimal("500000.00"), 1L);
    }
}
