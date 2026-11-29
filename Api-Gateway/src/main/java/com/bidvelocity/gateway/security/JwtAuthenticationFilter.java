package com.bidvelocity.gateway.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import javax.crypto.SecretKey;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(JwtAuthenticationFilter.class);

    private static final Set<String> STRIPPED_IDENTITY_HEADERS = Set.of(
            "x-user-id",
            "x-user-role",
            "x-username",
            "x-internal-service-token"
    );

    @Value("${jwt.secret}")
    private String secret;

    private SecretKey getSigningKey() {
        return Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {

        String path = request.getRequestURI();
        String method = request.getMethod();
        SanitizedHeaderRequestWrapper sanitizedRequest = new SanitizedHeaderRequestWrapper(request);

        // 1. Allow Pre-flight CORS OPTIONS requests
        if ("OPTIONS".equalsIgnoreCase(method)) {
            filterChain.doFilter(sanitizedRequest, response);
            return;
        }

        // 2. Allow public endpoints without requiring JWT (identity headers still stripped)
        if (isPublicEndpoint(request)) {
            log.debug("Public endpoint allowed: {} {}", method, path);
            filterChain.doFilter(sanitizedRequest, response);
            return;
        }

        // 3. For protected endpoints, check the Authorization header
        String authHeader = request.getHeader("Authorization");

        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            log.warn("Unauthorized access attempt to protected endpoint {} {}: Missing/invalid Authorization header", method, path);
            writeErrorResponse(response, HttpStatus.UNAUTHORIZED, "Missing or invalid Authorization header");
            return;
        }

        String token = authHeader.substring(7).trim();
        if (token.isEmpty()) {
            log.warn("Unauthorized access attempt to protected endpoint {} {}: Empty bearer token", method, path);
            writeErrorResponse(response, HttpStatus.UNAUTHORIZED, "Missing or invalid Authorization header");
            return;
        }

        // 4. Parse and validate JWT separately from downstream filterChain execution
        Claims claims;
        try {
            claims = Jwts.parser()
                    .verifyWith(getSigningKey())
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();

            if (claims.getExpiration() == null || !claims.getExpiration().after(new Date())) {
                log.warn("JWT token expired or missing expiration for request to {} {}", method, path);
                writeErrorResponse(response, HttpStatus.UNAUTHORIZED, "JWT token has expired");
                return;
            }
        } catch (ExpiredJwtException e) {
            log.warn("JWT token expired for request to {} {}", method, path);
            writeErrorResponse(response, HttpStatus.UNAUTHORIZED, "JWT token has expired");
            return;
        } catch (Exception e) {
            log.warn("Invalid JWT token for request to {} {}: {}", method, path, e.getMessage());
            writeErrorResponse(response, HttpStatus.UNAUTHORIZED, "Invalid JWT token");
            return;
        }

        // 5. Block direct external calls to internal-only highest-bid mutation endpoints
        if ("PUT".equalsIgnoreCase(method)
                && (path.matches("^/auctions/\\d+/highest-bid/?$")
                || path.matches("^/auctions/\\d+/revert-highest-bid/?$"))) {
            log.warn("Blocked external request to internal endpoint {} {} by user={}", method, path, claims.getSubject());
            writeErrorResponse(response, HttpStatus.FORBIDDEN, "Direct updates to highest bid are forbidden; place bids via Bidding Service");
            return;
        }

        // 6. Enforce Gateway Role-Based Access Control (RBAC)
        String userRole = claims.get("role") != null ? String.valueOf(claims.get("role")).trim().toUpperCase(Locale.ROOT) : "";
        if ((path.startsWith("/auth/admin") || path.startsWith("/api/bids/admin") || path.startsWith("/api/payments/admin"))
                && !"ADMIN".equals(userRole)) {
            log.warn("Access denied at Gateway for {} {} (role={})", method, path, userRole);
            writeErrorResponse(response, HttpStatus.FORBIDDEN, "Access denied: ADMIN role required");
            return;
        }
        if (path.startsWith("/auth/seller") && !"SELLER".equals(userRole) && !"ADMIN".equals(userRole)) {
            log.warn("Access denied at Gateway for {} {} (role={})", method, path, userRole);
            writeErrorResponse(response, HttpStatus.FORBIDDEN, "Access denied: SELLER or ADMIN role required");
            return;
        }
        if ("POST".equalsIgnoreCase(method) && (path.equals("/api/bids") || path.equals("/api/bids/"))
                && !"BIDDER".equals(userRole) && !"ADMIN".equals(userRole)) {
            log.warn("Access denied at Gateway for {} {} (role={})", method, path, userRole);
            writeErrorResponse(response, HttpStatus.FORBIDDEN, "Access denied: Seller accounts cannot place bids");
            return;
        }

        // 7. Populate only verified identity headers from validated JWT claims
        if (claims.get("userId") != null) {
            sanitizedRequest.setHeader("X-User-Id", String.valueOf(claims.get("userId")));
        }
        if (claims.get("role") != null) {
            sanitizedRequest.setHeader("X-User-Role", String.valueOf(claims.get("role")));
        }
        if (claims.getSubject() != null) {
            sanitizedRequest.setHeader("X-Username", claims.getSubject());
        }

        log.debug("JWT validated for user='{}', userId={}, path={}", claims.getSubject(), claims.get("userId"), path);

        // 7. Execute downstream chain outside JWT try/catch so downstream errors preserve HTTP status codes
        filterChain.doFilter(sanitizedRequest, response);
    }

    private boolean isPublicEndpoint(HttpServletRequest request) {
        String path = request.getRequestURI();
        String method = request.getMethod();

        // Public Auth, OpenAPI/Swagger & Actuator endpoints
        if (path.equals("/auth/register")
                || path.equals("/auth/login")
                || path.equals("/auth/health")
                || path.startsWith("/actuator")
                || path.startsWith("/v3/api-docs")
                || path.startsWith("/swagger-ui")
                || path.equals("/swagger-ui.html")
                || path.equals("/error")) {
            return true;
        }

        // Public GET requests for auction browsing
        if ("GET".equalsIgnoreCase(method)) {
            if (path.equals("/auctions")
                    || path.equals("/auctions/instance-info")
                    || path.matches("^/auctions/\\d+$")
                    || path.matches("^/auctions/\\d+/status$")) {
                return true;
            }
        }

        return false;
    }

    private void writeErrorResponse(HttpServletResponse response, HttpStatus status, String message) throws IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getWriter().write("{\"error\": \"" + message + "\"}");
    }

    private static class SanitizedHeaderRequestWrapper extends HttpServletRequestWrapper {
        private final Map<String, String> customHeaders = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);

        public SanitizedHeaderRequestWrapper(HttpServletRequest request) {
            super(request);
        }

        public void setHeader(String name, String value) {
            customHeaders.put(name, value);
        }

        private boolean isStrippedHeader(String name) {
            return name != null && STRIPPED_IDENTITY_HEADERS.contains(name.toLowerCase(Locale.ROOT));
        }

        @Override
        public String getHeader(String name) {
            String headerValue = customHeaders.get(name);
            if (headerValue != null) {
                return headerValue;
            }
            if (isStrippedHeader(name)) {
                return null;
            }
            return super.getHeader(name);
        }

        @Override
        public Enumeration<String> getHeaderNames() {
            Set<String> set = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
            Enumeration<String> e = ((HttpServletRequest) getRequest()).getHeaderNames();
            while (e != null && e.hasMoreElements()) {
                String name = e.nextElement();
                if (!isStrippedHeader(name)) {
                    set.add(name);
                }
            }
            set.addAll(customHeaders.keySet());
            return Collections.enumeration(set);
        }

        @Override
        public Enumeration<String> getHeaders(String name) {
            String headerValue = customHeaders.get(name);
            if (headerValue != null) {
                return Collections.enumeration(Collections.singletonList(headerValue));
            }
            if (isStrippedHeader(name)) {
                return Collections.emptyEnumeration();
            }
            return super.getHeaders(name);
        }
    }
}
