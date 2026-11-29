package com.bidvelocity.gateway.security;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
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

    private String generateToken(String username, Long userId, String role, Date expiration) {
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

    private String generateValidToken(String username, Long userId) {
        return generateToken(username, userId, "BIDDER", new Date(System.currentTimeMillis() + 3600000));
    }

    @Test
    @DisplayName("Public endpoint /auth/register must bypass JWT check")
    void testPublicRegisterAllowed() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/auth/register");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, filterChain);

        verify(filterChain, times(1)).doFilter(any(HttpServletRequest.class), eq(response));
        assertEquals(200, response.getStatus());
    }

    @Test
    @DisplayName("Public endpoint /auth/login must bypass JWT check")
    void testPublicLoginAllowed() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/auth/login");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, filterChain);

        verify(filterChain, times(1)).doFilter(any(HttpServletRequest.class), eq(response));
        assertEquals(200, response.getStatus());
    }

    @Test
    @DisplayName("Public GET /auctions must be accessible without token")
    void testPublicAuctionListAllowed() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/auctions");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, filterChain);

        verify(filterChain, times(1)).doFilter(any(HttpServletRequest.class), eq(response));
        assertEquals(200, response.getStatus());
    }

    @Test
    @DisplayName("Public GET /auctions/{id} must be accessible without token")
    void testPublicAuctionDetailsAllowed() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/auctions/123");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, filterChain);

        verify(filterChain, times(1)).doFilter(any(HttpServletRequest.class), eq(response));
        assertEquals(200, response.getStatus());
    }

    @Test
    @DisplayName("Protected POST /auctions without token must be rejected with 401")
    void testProtectedCreateAuctionWithoutTokenRejected() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/auctions");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, filterChain);

        verify(filterChain, never()).doFilter(any(), any());
        assertEquals(401, response.getStatus());
        assertTrue(response.getContentAsString().contains("Missing or invalid Authorization header"));
    }

    @Test
    @DisplayName("Protected POST /api/bids without token must be rejected with 401")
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
    @DisplayName("Protected endpoint with expired JWT must be rejected with 401")
    void testProtectedEndpointWithExpiredTokenRejected() throws Exception {
        String expiredToken = generateToken("bidder_test", 42L, "BIDDER", new Date(System.currentTimeMillis() - 60_000));
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/bids");
        request.addHeader("Authorization", "Bearer " + expiredToken);
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, filterChain);

        verify(filterChain, never()).doFilter(any(), any());
        assertEquals(401, response.getStatus());
        assertTrue(response.getContentAsString().contains("expired"));
    }

    @Test
    @DisplayName("Protected endpoint with JWT missing expiration must be rejected with 401")
    void testProtectedEndpointWithMissingExpirationRejected() throws Exception {
        String noExpToken = generateToken("bidder_test", 42L, "BIDDER", null);
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/bids");
        request.addHeader("Authorization", "Bearer " + noExpToken);
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, filterChain);

        verify(filterChain, never()).doFilter(any(), any());
        assertEquals(401, response.getStatus());
    }

    @Test
    @DisplayName("Protected endpoint with valid JWT forwards verified X-User-Id, X-Username, and X-User-Role")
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

    @Test
    @DisplayName("Spoofed X-User-Id, X-User-Role, and X-Internal-Service-Token headers are stripped")
    void testHeaderSpoofingPrevented() throws Exception {
        String token = generateValidToken("real_bidder", 7L);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/bids/bidder/7");
        request.addHeader("Authorization", "Bearer " + token);
        request.addHeader("x-user-id", "999");
        request.addHeader("X-USER-ROLE", "ADMIN");
        request.addHeader("X-Username", "spoofed_admin");
        request.addHeader("X-Internal-Service-Token", "forged-token");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, filterChain);

        ArgumentCaptor<HttpServletRequest> requestCaptor = ArgumentCaptor.forClass(HttpServletRequest.class);
        verify(filterChain, times(1)).doFilter(requestCaptor.capture(), eq(response));

        HttpServletRequest captured = requestCaptor.getValue();
        assertEquals("7", captured.getHeader("X-User-Id"));
        assertEquals("BIDDER", captured.getHeader("X-User-Role"));
        assertEquals("real_bidder", captured.getHeader("X-Username"));
        assertNull(captured.getHeader("X-Internal-Service-Token"));
    }

    @Test
    @DisplayName("Public routes also strip spoofed X-User-* and X-Internal-Service-Token headers")
    void testPublicRouteStripsSpoofedHeaders() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/auctions");
        request.addHeader("X-User-Id", "1");
        request.addHeader("X-User-Role", "ADMIN");
        request.addHeader("X-Internal-Service-Token", "forged");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, filterChain);

        ArgumentCaptor<HttpServletRequest> requestCaptor = ArgumentCaptor.forClass(HttpServletRequest.class);
        verify(filterChain, times(1)).doFilter(requestCaptor.capture(), eq(response));

        HttpServletRequest captured = requestCaptor.getValue();
        assertNull(captured.getHeader("X-User-Id"));
        assertNull(captured.getHeader("X-User-Role"));
        assertNull(captured.getHeader("X-Internal-Service-Token"));
    }

    @Test
    @DisplayName("Downstream service exceptions must NOT be masked as 401 Invalid JWT token")
    void testDownstreamErrorPreservedOutsideJwtCatch() throws Exception {
        String token = generateValidToken("bidder_test", 42L);
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/bids");
        request.addHeader("Authorization", "Bearer " + token);
        MockHttpServletResponse response = new MockHttpServletResponse();

        doThrow(new ServletException("Downstream connection refused"))
                .when(filterChain).doFilter(any(HttpServletRequest.class), eq(response));

        ServletException thrown = assertThrows(ServletException.class, () ->
                filter.doFilter(request, response, filterChain)
        );

        assertTrue(thrown.getMessage().contains("Downstream connection refused"));
        assertNotEquals(401, response.getStatus());
    }

    @Test
    @DisplayName("External PUT /auctions/{id}/highest-bid through Gateway is rejected with 403 Forbidden")
    void testDirectHighestBidUpdateRejectedWith403() throws Exception {
        String token = generateValidToken("bidder_test", 42L);
        MockHttpServletRequest request = new MockHttpServletRequest("PUT", "/auctions/10/highest-bid");
        request.addHeader("Authorization", "Bearer " + token);
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, filterChain);

        verify(filterChain, never()).doFilter(any(), any());
        assertEquals(403, response.getStatus());
        assertTrue(response.getContentAsString().contains("forbidden"));
    }

    @Test
    @DisplayName("BIDDER requesting /auth/admin/users is rejected at Gateway with 403 Forbidden")
    void testAdminRouteRejectsNonAdminWith403() throws Exception {
        String token = generateValidToken("bidder_test", 42L);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/auth/admin/users");
        request.addHeader("Authorization", "Bearer " + token);
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, filterChain);

        verify(filterChain, never()).doFilter(any(), any());
        assertEquals(403, response.getStatus());
        assertTrue(response.getContentAsString().contains("ADMIN"));
    }

    @Test
    @DisplayName("ADMIN requesting /auth/admin/users is allowed through Gateway")
    void testAdminRouteAllowsAdmin() throws Exception {
        String token = generateToken("admin_user", 1L, "ADMIN", new Date(System.currentTimeMillis() + 3600000));
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/auth/admin/users");
        request.addHeader("Authorization", "Bearer " + token);
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, filterChain);

        verify(filterChain, times(1)).doFilter(any(HttpServletRequest.class), eq(response));
        assertEquals(200, response.getStatus());
    }

    @Test
    @DisplayName("SELLER posting to /api/bids is rejected at Gateway with 403 Forbidden")
    void testSellerCannotPlaceBidAtGateway() throws Exception {
        String token = generateToken("seller_user", 9L, "SELLER", new Date(System.currentTimeMillis() + 3600000));
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/bids");
        request.addHeader("Authorization", "Bearer " + token);
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, filterChain);

        verify(filterChain, never()).doFilter(any(), any());
        assertEquals(403, response.getStatus());
        assertTrue(response.getContentAsString().contains("Seller"));
    }

    @Test
    @DisplayName("BIDDER requesting /auth/seller/listings is rejected at Gateway with 403 Forbidden")
    void testSellerRouteRejectsBidderWith403() throws Exception {
        String token = generateValidToken("bidder_test", 42L);
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/auth/seller/listings");
        request.addHeader("Authorization", "Bearer " + token);
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, filterChain);

        verify(filterChain, never()).doFilter(any(), any());
        assertEquals(403, response.getStatus());
    }

    @Test
    @DisplayName("External PUT /auctions/{id}/revert-highest-bid through Gateway is rejected with 403 Forbidden")
    void testDirectRevertHighestBidRejectedWith403() throws Exception {
        String token = generateValidToken("bidder_test", 42L);
        MockHttpServletRequest request = new MockHttpServletRequest("PUT", "/auctions/10/revert-highest-bid");
        request.addHeader("Authorization", "Bearer " + token);
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, filterChain);

        verify(filterChain, never()).doFilter(any(), any());
        assertEquals(403, response.getStatus());
    }
}
