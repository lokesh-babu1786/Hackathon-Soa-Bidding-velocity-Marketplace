package com.bidvelocity.auction.client;

import com.bidvelocity.auction.dto.PaymentRequest;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

@FeignClient(
        name = "PAYMENT-SERVICE",
        configuration = FeignConfig.class
)
public interface PaymentClient {

    @PostMapping("/api/payments")
    Object createPayment(@RequestBody PaymentRequest request);
}
