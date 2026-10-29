package com.bidvelocity.gateway.security;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;

import jakarta.servlet.http.HttpServletRequest;
import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class JwtAuthenticationFilterTest {

    private static final String TEST_SECRET = "BidVelocitySecretKeyForJwtAuthentication2026VerySecure";

    private JwtAuthenticationFilter filter;

    @Mock
    private FilterChain filterChain;

    @BeforeEach
    void setUp() {
        filter = new JwtAuthenticationFilter();
        ReflectionTestUtils.setField(filter, "secret", TEST_SECRET);
    }

    private String generateValidToken(String username, Long userId) {
        SecretKey key = Keys.hmacShaKeyFor(TEST_SECRET.getBytes(StandardCharsets.UTF_8));
        return Jwts.builder()
                .subject(username)
                .claim("userId", userId)
                .claim("role", "BIDDER")
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + 3600000))
                .signWith(key)
                .compact();
    }

    @Test
    @DisplayName("Public endpoint /auth/register must bypass JWT check")
    void testPublicRegisterAllowed() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/auth/register");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, filterChain);

        verify(filterChain, times(1)).doFilter(request, response);
        assertEquals(200, response.getStatus());
    }

    @Test
    @DisplayName("Public endpoint /auth/login must bypass JWT check")
    void testPublicLoginAllowed() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/auth/login");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, filterChain);

        verify(filterChain, times(1)).doFilter(request, response);
        assertEquals(200, response.getStatus());
    }

    @Test
    @DisplayName("Public GET /auctions must be accessible without token")
    void testPublicAuctionListAllowed() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/auctions");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, filterChain);

        verify(filterChain, times(1)).doFilter(request, response);
        assertEquals(200, response.getStatus());
    }

    @Test
    @DisplayName("Public GET /auctions/{id} must be accessible without token")
    void testPublicAuctionDetailsAllowed() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/auctions/123");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, filterChain);

        verify(filterChain, times(1)).doFilter(request, response);
        assertEquals(200, response.getStatus());
    }

    @Test
    @DisplayName("Protected POST /auctions (create auction) without token must be rejected with 401")
    void testProtectedCreateAuctionWithoutTokenRejected() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/auctions");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, filterChain);

        verify(filterChain, never()).doFilter(any(), any());
        assertEquals(401, response.getStatus());
        assertTrue(response.getContentAsString().contains("Missing or invalid Authorization header"));
    }

    @Test
    @DisplayName("Protected POST /api/bids (place bid) without token must be rejected with 401")
    void testProtectedPlaceBidWithoutTokenRejected() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/bids");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, filterChain);

        verify(filterChain, never()).doFilter(any(), any());
        assertEquals(401, response.getStatus());
        assertTrue(response.getContentAsString().contains("Missing or invalid Authorization header"));
    }

    @Test
    @DisplayName("Protected endpoint with invalid JWT must be rejected with 401")
    void testProtectedEndpointWithInvalidTokenRejected() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/bids");
        request.addHeader("Authorization", "Bearer invalid.token.payload");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, filterChain);

        verify(filterChain, never()).doFilter(any(), any());
        assertEquals(401, response.getStatus());
        assertTrue(response.getContentAsString().contains("Invalid JWT token"));
    }

    @Test
    @DisplayName("Protected endpoint with valid JWT must pass through and forward X-User-Id and X-Username headers")
    void testProtectedEndpointWithValidTokenAcceptedAndHeadersForwarded() throws Exception {
        String token = generateValidToken("bidder_test", 42L);
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/bids");
        request.addHeader("Authorization", "Bearer " + token);
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, filterChain);

        ArgumentCaptor<HttpServletRequest> requestCaptor = ArgumentCaptor.forClass(HttpServletRequest.class);
        verify(filterChain, times(1)).doFilter(requestCaptor.capture(), eq(response));
        assertEquals(200, response.getStatus());

        HttpServletRequest captured = requestCaptor.getValue();
        assertEquals("42", captured.getHeader("X-User-Id"));
        assertEquals("bidder_test", captured.getHeader("X-Username"));
        assertEquals("BIDDER", captured.getHeader("X-User-Role"));
    }
}
