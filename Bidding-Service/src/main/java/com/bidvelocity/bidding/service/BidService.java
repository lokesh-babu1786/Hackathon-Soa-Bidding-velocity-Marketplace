package com.bidvelocity.bidding.service;

import com.bidvelocity.bidding.client.AuctionClient;
import com.bidvelocity.bidding.dto.AuctionResponse;
import com.bidvelocity.bidding.dto.BidRequest;
import com.bidvelocity.bidding.dto.BidResponse;
import com.bidvelocity.bidding.entity.Bid;
import com.bidvelocity.bidding.repository.BidRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@Service
public class BidService {

    private static final Logger log = LoggerFactory.getLogger(BidService.class);

    private final BidRepository bidRepository;
    private final AuctionClient auctionClient;

    public BidService(
            BidRepository bidRepository,
            AuctionClient auctionClient) {
        this.bidRepository = bidRepository;
        this.auctionClient = auctionClient;
    }

    @Transactional
    public BidResponse placeBid(BidRequest request) {
        if (request.getAuctionId() == null || request.getAuctionId() <= 0) {
            throw new IllegalArgumentException("Invalid auction ID: Auction ID must be positive");
        }
        if (request.getAmount() == null || request.getAmount().compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Bid amount must be greater than zero");
        }

        // Derive or verify bidder identity from SecurityContext
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof Long currentUserId) {
            if (request.getBidderId() == null) {
                request.setBidderId(currentUserId);
            } else if (!request.getBidderId().equals(currentUserId)) {
                log.warn("Bidder ID mismatch: token user={}, requested bidderId={}", currentUserId, request.getBidderId());
                request.setBidderId(currentUserId); // Enforce authenticated identity
            }
        }

        if (request.getBidderId() == null || request.getBidderId() <= 0) {
            throw new IllegalArgumentException("Invalid bidder ID: Bidder ID must be positive");
        }

        log.info("Processing bid: auctionId={}, bidderId={}, amount={}",
                request.getAuctionId(), request.getBidderId(), request.getAmount());

        // Step 1: Verify auction exists and enforce seller self-bidding prevention
        AuctionResponse auction = auctionClient.getAuction(request.getAuctionId());
        if (auction == null) {
            throw new IllegalArgumentException("Auction not found with id: " + request.getAuctionId());
        }

        if (auction.getSellerId() != null && auction.getSellerId().equals(request.getBidderId())) {
            log.warn("Self-bidding rejected: seller {} attempted to bid on auction {}", request.getBidderId(), request.getAuctionId());
            throw new IllegalArgumentException("Sellers cannot bid on their own auction");
        }

        // Step 2: Update highest bid in Auction-Service (triggers optimistic locking & time check)
        auctionClient.updateHighestBid(
                request.getAuctionId(),
                request.getAmount(),
                request.getBidderId()
        );

        // Step 3: Persist valid bid in Bidding-Service
        Bid bid = new Bid();
        bid.setAuctionId(request.getAuctionId());
        bid.setBidderId(request.getBidderId());
        bid.setAmount(request.getAmount());
        bid.setBidTime(LocalDateTime.now());
        bid.setStatus("VALID");

        Bid savedBid = bidRepository.save(bid);
        log.info("Bid recorded successfully: bidId={}, auctionId={}, amount={}",
                savedBid.getId(), savedBid.getAuctionId(), savedBid.getAmount());

        return convertToResponse(savedBid);
    }

    public List<BidResponse> getBidsByAuction(Long auctionId) {
        return bidRepository
                .findByAuctionIdOrderByAmountDesc(auctionId)
                .stream()
                .map(this::convertToResponse)
                .toList();
    }

    public BidResponse getHighestBid(Long auctionId) {
        return bidRepository
                .findTopByAuctionIdOrderByAmountDesc(auctionId)
                .map(this::convertToResponse)
                .orElse(null);
    }

    public List<BidResponse> getBidsByBidder(Long bidderId) {
        return bidRepository
                .findByBidderId(bidderId)
                .stream()
                .map(this::convertToResponse)
                .toList();
    }

    private BidResponse convertToResponse(Bid bid) {
        return new BidResponse(
                bid.getId(),
                bid.getAuctionId(),
                bid.getBidderId(),
                bid.getAmount(),
                bid.getBidTime(),
                bid.getStatus()
        );
    }
}
