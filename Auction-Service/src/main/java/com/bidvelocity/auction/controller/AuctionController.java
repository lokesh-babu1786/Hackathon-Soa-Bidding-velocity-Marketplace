package com.bidvelocity.auction.controller;

import com.bidvelocity.auction.dto.AuctionRequest;
import com.bidvelocity.auction.dto.AuctionResponse;
import com.bidvelocity.auction.entity.AuctionStatus;
import com.bidvelocity.auction.service.AuctionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/auctions")
@Tag(name = "Auctions", description = "Auction creation, lifecycle state transitions, browsing, and highest-bid clearance")
public class AuctionController {

    private final AuctionService auctionService;

    @Value("${server.port:8002}")
    private String serverPort;

    public AuctionController(AuctionService auctionService) {
        this.auctionService = auctionService;
    }

    @PostMapping
    @Operation(summary = "Create a new auction listing", security = @SecurityRequirement(name = "bearerAuth"))
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Auction created"),
            @ApiResponse(responseCode = "400", description = "Invalid auction payload"),
            @ApiResponse(responseCode = "401", description = "Unauthorized")
    })
    public ResponseEntity<AuctionResponse> createAuction(
            @Valid @RequestBody AuctionRequest request) {
        AuctionResponse response = auctionService.createAuction(request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .header("X-Instance-Port", serverPort)
                .body(response);
    }

    @GetMapping
    @Operation(summary = "List all auctions")
    public ResponseEntity<List<AuctionResponse>> getAllAuctions() {
        return ResponseEntity.ok()
                .header("X-Instance-Port", serverPort)
                .body(auctionService.getAllAuctions());
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get auction details by ID")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Auction found"),
            @ApiResponse(responseCode = "404", description = "Auction not found")
    })
    public ResponseEntity<AuctionResponse> getAuctionById(@PathVariable Long id) {
        return ResponseEntity.ok()
                .header("X-Instance-Port", serverPort)
                .body(auctionService.getAuctionById(id));
    }

    @GetMapping("/seller/{sellerId}")
    @Operation(summary = "List auctions owned by a seller", security = @SecurityRequirement(name = "bearerAuth"))
    public ResponseEntity<List<AuctionResponse>> getAuctionsBySeller(@PathVariable Long sellerId) {
        return ResponseEntity.ok()
                .header("X-Instance-Port", serverPort)
                .body(auctionService.getAuctionsBySeller(sellerId));
    }

    @GetMapping("/instance-info")
    @Operation(summary = "Get Auction-Service instance port info")
    public ResponseEntity<Map<String, String>> getInstanceInfo() {
        return ResponseEntity.ok(Map.of(
                "service", "Auction-Service",
                "instancePort", serverPort
        ));
    }

    @PutMapping("/{id}")
    @Operation(summary = "Update an UPCOMING auction listing", security = @SecurityRequirement(name = "bearerAuth"))
    public ResponseEntity<AuctionResponse> updateAuction(
            @PathVariable Long id,
            @Valid @RequestBody AuctionRequest request) {
        return ResponseEntity.ok()
                .header("X-Instance-Port", serverPort)
                .body(auctionService.updateAuction(id, request));
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Delete an UPCOMING auction with no bids", security = @SecurityRequirement(name = "bearerAuth"))
    public ResponseEntity<String> deleteAuction(@PathVariable Long id) {
        auctionService.deleteAuction(id);
        return ResponseEntity.ok()
                .header("X-Instance-Port", serverPort)
                .body("Auction deleted successfully");
    }

    @PostMapping("/{id}/start")
    @Operation(summary = "Start an UPCOMING auction", security = @SecurityRequirement(name = "bearerAuth"))
    public ResponseEntity<AuctionResponse> startAuction(@PathVariable Long id) {
        return ResponseEntity.ok(auctionService.startAuction(id));
    }

    @PostMapping("/{id}/close")
    @Operation(summary = "Close an ACTIVE auction and trigger winner payment", security = @SecurityRequirement(name = "bearerAuth"))
    public ResponseEntity<AuctionResponse> closeAuction(@PathVariable Long id) {
        return ResponseEntity.ok(auctionService.closeAuction(id));
    }

    @GetMapping("/{id}/status")
    @Operation(summary = "Get current auction lifecycle status")
    public ResponseEntity<AuctionStatus> getAuctionStatus(@PathVariable Long id) {
        return ResponseEntity.ok(auctionService.getAuctionStatus(id));
    }

    @PutMapping("/{id}/highest-bid")
    @Operation(summary = "Internal endpoint to update highest bid via Bidding-Service", security = @SecurityRequirement(name = "bearerAuth"))
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Highest bid updated"),
            @ApiResponse(responseCode = "403", description = "Forbidden: INTERNAL_SERVICE role required"),
            @ApiResponse(responseCode = "409", description = "Optimistic locking conflict")
    })
    public ResponseEntity<AuctionResponse> updateHighestBid(
            @PathVariable Long id,
            @RequestParam BigDecimal amount,
            @RequestParam Long bidderId) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        boolean isInternalService = auth != null && auth.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .anyMatch("ROLE_INTERNAL_SERVICE"::equals);
        if (!isInternalService) {
            throw new SecurityException("Direct updates to highest bid are forbidden; place bids via Bidding Service");
        }
        return ResponseEntity.ok(
                auctionService.updateHighestBid(id, amount, bidderId)
        );
    }

    @PutMapping("/{id}/revert-highest-bid")
    @Operation(summary = "Internal compensating endpoint to revert highest bid on Bidding-Service failure", security = @SecurityRequirement(name = "bearerAuth"))
    public ResponseEntity<AuctionResponse> revertHighestBid(
            @PathVariable Long id,
            @RequestParam BigDecimal expectedAmount,
            @RequestParam Long expectedBidderId,
            @RequestParam(required = false) BigDecimal previousAmount,
            @RequestParam(required = false) Long previousBidderId) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        boolean isInternalService = auth != null && auth.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .anyMatch("ROLE_INTERNAL_SERVICE"::equals);
        if (!isInternalService) {
            throw new SecurityException("Direct compensation calls to highest bid are forbidden");
        }
        return ResponseEntity.ok(
                auctionService.revertHighestBid(id, expectedAmount, expectedBidderId, previousAmount, previousBidderId)
        );
    }
}
