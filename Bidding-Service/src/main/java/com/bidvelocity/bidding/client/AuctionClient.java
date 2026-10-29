package com.bidvelocity.bidding.client;

import com.bidvelocity.bidding.dto.AuctionResponse;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.math.BigDecimal;

@FeignClient(
        name = "AUCTION-SERVICE",
        configuration = FeignConfig.class
)
public interface AuctionClient {

    @GetMapping("/auctions/{id}")
    AuctionResponse getAuction(@PathVariable("id") Long id);

    @PutMapping("/auctions/{id}/highest-bid")
    AuctionResponse updateHighestBid(
            @PathVariable("id") Long id,
            @RequestParam("amount") BigDecimal amount,
            @RequestParam("bidderId") Long bidderId
    );
}
