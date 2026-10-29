package com.bidvelocity.payment.client;

import com.bidvelocity.payment.dto.AuctionResponse;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

@FeignClient(name = "AUCTION-SERVICE", configuration = FeignConfig.class)
public interface AuctionClient {

    @GetMapping("/auctions/{id}")
    AuctionResponse getAuctionById(@PathVariable("id") Long id);
}
