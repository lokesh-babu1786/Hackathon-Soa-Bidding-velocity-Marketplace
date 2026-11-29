package com.bidvelocity.bidding.controller;

import com.bidvelocity.bidding.dto.BidRequest;
import com.bidvelocity.bidding.dto.BidResponse;
import com.bidvelocity.bidding.service.BidService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/bids")
@Tag(name = "Bidding", description = "Real-time bid placement, highest bid lookup, and bid history")
@SecurityRequirement(name = "bearerAuth")
public class BidController {

    private final BidService bidService;

    public BidController(BidService bidService) {
        this.bidService = bidService;
    }

    @PostMapping
    @Operation(summary = "Place a bid on an active auction")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Bid accepted and recorded"),
            @ApiResponse(responseCode = "400", description = "Invalid bid amount or seller self-bid"),
            @ApiResponse(responseCode = "401", description = "Unauthorized"),
            @ApiResponse(responseCode = "403", description = "Forbidden role"),
            @ApiResponse(responseCode = "409", description = "Concurrent optimistic locking conflict")
    })
    public ResponseEntity<BidResponse> placeBid(
            @Valid @RequestBody BidRequest request) {
        return ResponseEntity.ok(bidService.placeBid(request));
    }

    @GetMapping("/auction/{auctionId}")
    @Operation(summary = "Get all bids for an auction ordered highest first")
    public ResponseEntity<List<BidResponse>> getAuctionBids(
            @PathVariable Long auctionId) {
        return ResponseEntity.ok(bidService.getBidsByAuction(auctionId));
    }

    @GetMapping("/auction/{auctionId}/highest")
    @Operation(summary = "Get the current highest bid for an auction")
    public ResponseEntity<BidResponse> getHighestBid(
            @PathVariable Long auctionId) {
        return ResponseEntity.ok(bidService.getHighestBid(auctionId));
    }

    @GetMapping("/bidder/{bidderId}")
    @Operation(summary = "Get bid history for a specific bidder (owner or ADMIN)")
    public ResponseEntity<List<BidResponse>> getBidderBids(
            @PathVariable Long bidderId) {
        return ResponseEntity.ok(bidService.getBidsByBidder(bidderId));
    }

    @GetMapping("/admin/all")
    @Operation(summary = "List all marketplace bids (ADMIN only)")
    public ResponseEntity<List<BidResponse>> getAllBidsForAdmin() {
        return ResponseEntity.ok(bidService.getAllBidsForAdmin());
    }
}
