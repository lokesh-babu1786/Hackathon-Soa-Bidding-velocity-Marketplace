package com.bidvelocity.auction.security;

import com.bidvelocity.auction.controller.AuctionController;
import com.bidvelocity.auction.dto.AuctionResponse;
import com.bidvelocity.auction.service.AuctionService;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import javax.crypto.SecretKey;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AuctionSecurityTest {

    private static final String TEST_SECRET = "BidVelocitySecretKeyForJwtAuthentication2026VerySecure";

    private JwtService jwtService;
    private JwtAuthenticationFilter filter;

    @BeforeEach
    void setUp() {
        jwtService = new JwtService();
        ReflectionTestUtils.setField(jwtService, "secret", TEST_SECRET);
        filter = new JwtAuthenticationFilter(jwtService);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private String generateUserToken(Long userId, String username, String role, Date expiration) {
        SecretKey key = Keys.hmacShaKeyFor(TEST_SECRET.getBytes(StandardCharsets.UTF_8));
        var builder = Jwts.builder()
                .subject(username)
                .claim("userId", userId)
                .claim("role", role)
                .issuedAt(new Date())
                .signWith(key);
        if (expiration != null) {
            builder.expiration(expiration);
        }
        return builder.compact();
    }

    @Test
    @DisplayName("Spoofed X-User-Id and X-User-Role headers without JWT must NOT authenticate caller")
    void testRawIdentityHeadersIgnoredWithoutJwt() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/auctions");
        request.addHeader("X-User-Id", "1");
        request.addHeader("X-User-Role", "ADMIN");
        request.addHeader("X-Username", "admin");
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        filter.doFilter(request, response, chain);

        assertNull(SecurityContextHolder.getContext().getAuthentication());
        verify(chain, times(1)).doFilter(request, response);
    }

    @Test
    @DisplayName("Valid JWT authenticates caller with userId and role")
    void testValidJwtAuthenticatesUser() throws Exception {
        String token = generateUserToken(25L, "bidder25", "BIDDER", new Date(System.currentTimeMillis() + 60_000));
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/auctions");
        request.addHeader("Authorization", "Bearer " + token);
        request.addHeader("X-User-Id", "999");
        request.addHeader("X-User-Role", "ADMIN");
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        filter.doFilter(request, response, chain);

        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        assertNotNull(auth);
        assertEquals(25L, auth.getPrincipal());
        assertTrue(auth.getAuthorities().stream().anyMatch(a -> "ROLE_BIDDER".equals(a.getAuthority())));
        assertFalse(auth.getAuthorities().stream().anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority())));
    }

    @Test
    @DisplayName("Valid X-Internal-Service-Token grants ROLE_INTERNAL_SERVICE")
    void testValidInternalServiceTokenGrantsRole() throws Exception {
        String internalToken = jwtService.generateInternalServiceToken("BIDDING-SERVICE");
        MockHttpServletRequest request = new MockHttpServletRequest("PUT", "/auctions/1/highest-bid");
        request.addHeader(JwtAuthenticationFilter.INTERNAL_SERVICE_HEADER, internalToken);
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        filter.doFilter(request, response, chain);

        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        assertNotNull(auth);
        assertTrue(auth.getAuthorities().stream().anyMatch(a -> "ROLE_INTERNAL_SERVICE".equals(a.getAuthority())));
    }

    @Test
    @DisplayName("JWT missing expiration is rejected by Auction-Service JwtService")
    void testTokenWithoutExpirationRejected() {
        String noExpToken = generateUserToken(10L, "user10", "BIDDER", null);
        assertFalse(jwtService.isTokenValid(noExpToken));
    }

    @Test
    @DisplayName("AuctionController.updateHighestBid rejects ordinary ADMIN/BIDDER without ROLE_INTERNAL_SERVICE")
    void testUpdateHighestBidControllerRejectsNonInternalCaller() {
        AuctionService auctionService = mock(AuctionService.class);
        AuctionController controller = new AuctionController(auctionService);

        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(1L, null, List.of(new SimpleGrantedAuthority("ROLE_ADMIN")))
        );

        assertThrows(SecurityException.class, () ->
                controller.updateHighestBid(1L, new BigDecimal("600000.00"), 2L)
        );
        verify(auctionService, never()).updateHighestBid(any(), any(), any());
    }

    @Test
    @DisplayName("AuctionController.updateHighestBid allows trusted ROLE_INTERNAL_SERVICE")
    void testUpdateHighestBidControllerAllowsInternalService() {
        AuctionService auctionService = mock(AuctionService.class);
        AuctionResponse expected = new AuctionResponse();
        expected.setId(1L);
        expected.setCurrentHighestBid(new BigDecimal("600000.00"));
        when(auctionService.updateHighestBid(1L, new BigDecimal("600000.00"), 2L)).thenReturn(expected);

        AuctionController controller = new AuctionController(auctionService);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(2L, null, List.of(
                        new SimpleGrantedAuthority("ROLE_BIDDER"),
                        new SimpleGrantedAuthority("ROLE_INTERNAL_SERVICE")
                ))
        );

        var response = controller.updateHighestBid(1L, new BigDecimal("600000.00"), 2L);
        assertEquals(200, response.getStatusCode().value());
        assertEquals(new BigDecimal("600000.00"), response.getBody().getCurrentHighestBid());
    }
}
