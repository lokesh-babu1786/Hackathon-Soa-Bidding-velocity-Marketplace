package com.bidvelocity.auth.security;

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

class JwtServiceAndSecurityTest {

    private static final String TEST_SECRET = "BidVelocitySecretKeyForJwtAuthentication2026VerySecure";

    private JwtService jwtService;
    private JwtAuthenticationFilter filter;

    @BeforeEach
    void setUp() {
        jwtService = new JwtService();
        ReflectionTestUtils.setField(jwtService, "secret", TEST_SECRET);
        ReflectionTestUtils.setField(jwtService, "expiration", 3_600_000L);
        filter = new JwtAuthenticationFilter(jwtService);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("Generated JWT preserves exact userId, username, and role")
    void testGenerateAndExtractClaims() {
        String token = jwtService.generateToken(77L, "admin_user", "ADMIN");

        assertTrue(jwtService.isTokenValid(token));
        assertEquals(77L, jwtService.extractUserId(token));
        assertEquals("admin_user", jwtService.extractUsername(token));
        assertEquals("ADMIN", jwtService.extractRole(token));
    }

    @Test
    @DisplayName("Expired JWT is rejected by JwtService")
    void testExpiredJwtRejected() {
        SecretKey key = Keys.hmacShaKeyFor(TEST_SECRET.getBytes(StandardCharsets.UTF_8));
        String expiredToken = Jwts.builder()
                .subject("bidder1")
                .claim("userId", 10L)
                .claim("role", "BIDDER")
                .expiration(new Date(System.currentTimeMillis() - 10_000))
                .signWith(key)
                .compact();

        assertFalse(jwtService.isTokenValid(expiredToken));
    }

    @Test
    @DisplayName("JWT without expiration is rejected by JwtService")
    void testMissingExpirationJwtRejected() {
        SecretKey key = Keys.hmacShaKeyFor(TEST_SECRET.getBytes(StandardCharsets.UTF_8));
        String noExpToken = Jwts.builder()
                .subject("bidder1")
                .claim("userId", 10L)
                .claim("role", "BIDDER")
                .signWith(key)
                .compact();

        assertFalse(jwtService.isTokenValid(noExpToken));
    }

    @Test
    @DisplayName("Valid JWT populates SecurityContext with ROLE_ADMIN or ROLE_BIDDER")
    void testJwtFilterPopulatesRoleAuthority() throws Exception {
        String token = jwtService.generateToken(5L, "admin_user", "ADMIN");
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/auth/admin/users");
        request.addHeader("Authorization", "Bearer " + token);
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        filter.doFilter(request, response, chain);

        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        assertNotNull(auth);
        assertEquals("admin_user", auth.getName());
        assertTrue(auth.getAuthorities().stream().anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority())));
        verify(chain, times(1)).doFilter(request, response);
    }

    @Test
    @DisplayName("Invalid JWT clears SecurityContext")
    void testInvalidJwtClearsSecurityContext() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/auth/profile");
        request.addHeader("Authorization", "Bearer bad.jwt.token");
        MockHttpServletResponse response = new MockHttpServletResponse();
        FilterChain chain = mock(FilterChain.class);

        filter.doFilter(request, response, chain);

        assertNull(SecurityContextHolder.getContext().getAuthentication());
        verify(chain, times(1)).doFilter(request, response);
    }
}
