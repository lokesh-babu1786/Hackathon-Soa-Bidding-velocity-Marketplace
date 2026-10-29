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

        // 1. Allow Pre-flight CORS OPTIONS requests
        if ("OPTIONS".equalsIgnoreCase(method)) {
            filterChain.doFilter(request, response);
            return;
        }

        // 2. Allow public endpoints without requiring JWT
        if (isPublicEndpoint(request)) {
            log.debug("Public endpoint allowed: {} {}", method, path);
            filterChain.doFilter(request, response);
            return;
        }

        // 3. For protected endpoints, check the Authorization header
        String authHeader = request.getHeader("Authorization");

        if (authHeader == null || !authHeader.startsWith("Bearer ")) {
            log.warn("Unauthorized access attempt to protected endpoint {} {}: Missing/invalid Authorization header", method, path);
            writeErrorResponse(response, HttpStatus.UNAUTHORIZED, "Missing or invalid Authorization header");
            return;
        }

        String token = authHeader.substring(7);

        try {
            Claims claims = Jwts.parser()
                    .verifyWith(getSigningKey())
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();

            // Wrap request to forward verified identity headers downstream
            HeaderMapRequestWrapper wrappedRequest = new HeaderMapRequestWrapper(request);
            if (claims.get("userId") != null) {
                wrappedRequest.addHeader("X-User-Id", String.valueOf(claims.get("userId")));
            }
            if (claims.get("role") != null) {
                wrappedRequest.addHeader("X-User-Role", String.valueOf(claims.get("role")));
            }
            if (claims.getSubject() != null) {
                wrappedRequest.addHeader("X-Username", claims.getSubject());
            }

            log.debug("JWT validated for user='{}', userId={}, path={}", claims.getSubject(), claims.get("userId"), path);
            filterChain.doFilter(wrappedRequest, response);

        } catch (ExpiredJwtException e) {
            log.warn("JWT token expired for request to {} {}", method, path);
            writeErrorResponse(response, HttpStatus.UNAUTHORIZED, "JWT token has expired");
        } catch (Exception e) {
            log.warn("Invalid JWT token for request to {} {}: {}", method, path, e.getMessage());
            writeErrorResponse(response, HttpStatus.UNAUTHORIZED, "Invalid JWT token");
        }
    }

    private boolean isPublicEndpoint(HttpServletRequest request) {
        String path = request.getRequestURI();
        String method = request.getMethod();

        // Public Auth & Actuator endpoints
        if (path.equals("/auth/register")
                || path.equals("/auth/login")
                || path.equals("/auth/health")
                || path.startsWith("/actuator")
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

    private static class HeaderMapRequestWrapper extends HttpServletRequestWrapper {
        private final Map<String, String> customHeaders = new HashMap<>();

        public HeaderMapRequestWrapper(HttpServletRequest request) {
            super(request);
        }

        public void addHeader(String name, String value) {
            customHeaders.put(name, value);
        }

        @Override
        public String getHeader(String name) {
            String headerValue = customHeaders.get(name);
            if (headerValue != null) {
                return headerValue;
            }
            return super.getHeader(name);
        }

        @Override
        public Enumeration<String> getHeaderNames() {
            Set<String> set = new HashSet<>(customHeaders.keySet());
            Enumeration<String> e = ((HttpServletRequest) getRequest()).getHeaderNames();
            while (e != null && e.hasMoreElements()) {
                set.add(e.nextElement());
            }
            return Collections.enumeration(set);
        }

        @Override
        public Enumeration<String> getHeaders(String name) {
            String headerValue = customHeaders.get(name);
            if (headerValue != null) {
                return Collections.enumeration(Collections.singletonList(headerValue));
            }
            return super.getHeaders(name);
        }
    }
}
