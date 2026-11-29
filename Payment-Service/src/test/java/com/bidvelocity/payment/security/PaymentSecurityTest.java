package com.bidvelocity.payment.security;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PaymentSecurityTest {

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

    @Test
    @DisplayName("Spoofed X-User-Id and X-User-Role headers without JWT must NOT authenticate caller")
    void testRawHeadersIgnoredWithoutJwt() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/payments/winner/2");
        request.addHeader("X-User-Id", "2");
        request.addHeader("X-User-Role", "ADMIN");
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        filter.doFilter(request, response, chain);

        assertNull(SecurityContextHolder.getContext().getAuthentication());
        verify(chain, times(1)).doFilter(request, response);
    }

    @Test
    @DisplayName("Valid internal service token authenticates scheduled auction closure calls")
    void testInternalServiceTokenAuthenticates() throws Exception {
        String internalToken = jwtService.generateInternalServiceToken("AUCTION-SERVICE");
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/payments");
        request.addHeader(JwtAuthenticationFilter.INTERNAL_SERVICE_HEADER, internalToken);
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        filter.doFilter(request, response, chain);

        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        assertNotNull(auth);
        assertTrue(auth.getAuthorities().stream().anyMatch(a -> "ROLE_INTERNAL_SERVICE".equals(a.getAuthority())));
    }

    @Test
    @DisplayName("JWT without expiration claim is rejected")
    void testMissingExpirationRejected() {
        SecretKey key = Keys.hmacShaKeyFor(TEST_SECRET.getBytes(StandardCharsets.UTF_8));
        String noExpToken = Jwts.builder()
                .subject("winner2")
                .claim("userId", 2L)
                .claim("role", "BIDDER")
                .signWith(key)
                .compact();

        assertFalse(jwtService.isTokenValid(noExpToken));
    }
}
