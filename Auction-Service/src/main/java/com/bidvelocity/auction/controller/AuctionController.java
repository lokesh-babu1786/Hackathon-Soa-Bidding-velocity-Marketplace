package com.bidvelocity.auction.controller;

import com.bidvelocity.auction.dto.AuctionRequest;
import com.bidvelocity.auction.dto.AuctionResponse;
import com.bidvelocity.auction.entity.AuctionStatus;
import com.bidvelocity.auction.service.AuctionService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;

@RestController
@RequestMapping("/auctions")
public class AuctionController {

    private final AuctionService auctionService;

    public AuctionController(AuctionService auctionService) {
        this.auctionService = auctionService;
    }

    @PostMapping
    public ResponseEntity<AuctionResponse> createAuction(
            @Valid @RequestBody AuctionRequest request) {
        AuctionResponse response = auctionService.createAuction(request);
        return new ResponseEntity<>(response, HttpStatus.CREATED);
    }

    @GetMapping
    public ResponseEntity<List<AuctionResponse>> getAllAuctions() {
        return ResponseEntity.ok(auctionService.getAllAuctions());
    }

    @GetMapping("/{id}")
    public ResponseEntity<AuctionResponse> getAuctionById(@PathVariable Long id) {
        return ResponseEntity.ok(auctionService.getAuctionById(id));
    }

    @GetMapping("/seller/{sellerId}")
    public ResponseEntity<List<AuctionResponse>> getAuctionsBySeller(@PathVariable Long sellerId) {
        return ResponseEntity.ok(auctionService.getAuctionsBySeller(sellerId));
    }

    @PutMapping("/{id}")
    public ResponseEntity<AuctionResponse> updateAuction(
            @PathVariable Long id,
            @Valid @RequestBody AuctionRequest request) {
        return ResponseEntity.ok(auctionService.updateAuction(id, request));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<String> deleteAuction(@PathVariable Long id) {
        auctionService.deleteAuction(id);
        return ResponseEntity.ok("Auction deleted successfully");
    }

    @PostMapping("/{id}/start")
    public ResponseEntity<AuctionResponse> startAuction(@PathVariable Long id) {
        return ResponseEntity.ok(auctionService.startAuction(id));
    }

    @PostMapping("/{id}/close")
    public ResponseEntity<AuctionResponse> closeAuction(@PathVariable Long id) {
        return ResponseEntity.ok(auctionService.closeAuction(id));
    }

    @GetMapping("/{id}/status")
    public ResponseEntity<AuctionStatus> getAuctionStatus(@PathVariable Long id) {
        return ResponseEntity.ok(auctionService.getAuctionStatus(id));
    }

    @PutMapping("/{id}/highest-bid")
    public ResponseEntity<AuctionResponse> updateHighestBid(
            @PathVariable Long id,
            @RequestParam BigDecimal amount,
            @RequestParam Long bidderId) {
        return ResponseEntity.ok(
                auctionService.updateHighestBid(id, amount, bidderId)
        );
    }
}
