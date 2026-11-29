package com.bidvelocity.auction.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    public static final String INTERNAL_SERVICE_HEADER = "X-Internal-Service-Token";

    private final JwtService jwtService;

    public JwtAuthenticationFilter(JwtService jwtService) {
        this.jwtService = jwtService;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain)
            throws ServletException, IOException {

        String authorizationHeader = request.getHeader("Authorization");
        String internalServiceToken = request.getHeader(INTERNAL_SERVICE_HEADER);

        Long userId = null;
        String username = null;
        String role = null;

        if (authorizationHeader != null && authorizationHeader.startsWith("Bearer ")) {
            String token = authorizationHeader.substring(7).trim();
            try {
                if (!token.isEmpty() && jwtService.isTokenValid(token)) {
                    username = jwtService.extractUsername(token);
                    userId = jwtService.extractUserId(token);
                    role = jwtService.extractRole(token);
                }
            } catch (Exception e) {
                username = null;
                userId = null;
                role = null;
            }
        }

        boolean validInternalService = false;
        String internalServiceName = null;
        if (internalServiceToken != null && !internalServiceToken.isBlank()) {
            try {
                if (jwtService.isInternalServiceTokenValid(internalServiceToken.trim())) {
                    validInternalService = true;
                    internalServiceName = jwtService.extractUsername(internalServiceToken.trim());
                }
            } catch (Exception ignored) {
                validInternalService = false;
            }
        }

        // Never trust raw X-User-Id or X-User-Role headers; authenticate only from verified JWTs
        if ((userId != null || validInternalService) && SecurityContextHolder.getContext().getAuthentication() == null) {
            List<SimpleGrantedAuthority> authorities = new ArrayList<>();
            if (role != null && !role.isBlank()) {
                authorities.add(new SimpleGrantedAuthority("ROLE_" + role));
            }
            if (validInternalService) {
                authorities.add(new SimpleGrantedAuthority("ROLE_INTERNAL_SERVICE"));
            }

            Object principal = userId != null ? userId : (username != null ? username : internalServiceName);
            UsernamePasswordAuthenticationToken authentication =
                    new UsernamePasswordAuthenticationToken(
                            principal,
                            null,
                            authorities
                    );

            authentication.setDetails(
                    new WebAuthenticationDetailsSource().buildDetails(request)
            );

            SecurityContextHolder.getContext().setAuthentication(authentication);
        }

        filterChain.doFilter(request, response);
    }
}
