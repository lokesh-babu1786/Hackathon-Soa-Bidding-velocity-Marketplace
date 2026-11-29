package com.bidvelocity.auction.client;

import com.bidvelocity.auction.security.JwtAuthenticationFilter;
import com.bidvelocity.auction.security.JwtService;
import feign.RequestInterceptor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

@Configuration
public class FeignConfig {

    private final JwtService jwtService;

    public FeignConfig(JwtService jwtService) {
        this.jwtService = jwtService;
    }

    @Bean
    public RequestInterceptor requestInterceptor() {
        return requestTemplate -> {
            ServletRequestAttributes attributes =
                    (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();

            if (attributes != null) {
                String authorization = attributes.getRequest().getHeader("Authorization");
                if (authorization != null && !authorization.isBlank()) {
                    requestTemplate.header("Authorization", authorization);
                }
            }

            requestTemplate.header(
                    JwtAuthenticationFilter.INTERNAL_SERVICE_HEADER,
                    jwtService.generateInternalServiceToken("AUCTION-SERVICE")
            );
        };
    }
}
