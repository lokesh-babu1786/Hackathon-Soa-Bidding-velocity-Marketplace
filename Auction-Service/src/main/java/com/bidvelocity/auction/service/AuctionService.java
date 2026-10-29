package com.bidvelocity.auction.service;

import com.bidvelocity.auction.client.PaymentClient;
import com.bidvelocity.auction.dto.AuctionRequest;
import com.bidvelocity.auction.dto.AuctionResponse;
import com.bidvelocity.auction.dto.PaymentRequest;
import com.bidvelocity.auction.entity.Auction;
import com.bidvelocity.auction.entity.AuctionStatus;
import com.bidvelocity.auction.exception.ResourceNotFoundException;
import com.bidvelocity.auction.repository.AuctionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@Service
public class AuctionService {

    private static final Logger log = LoggerFactory.getLogger(AuctionService.class);

    private final AuctionRepository auctionRepository;
    private final PaymentClient paymentClient;

    public AuctionService(
            AuctionRepository auctionRepository,
            @Autowired(required = false) PaymentClient paymentClient) {
        this.auctionRepository = auctionRepository;
        this.paymentClient = paymentClient;
    }

    public AuctionResponse createAuction(AuctionRequest request) {
        if (request.getItemName() == null || request.getItemName().trim().isEmpty()) {
            throw new IllegalArgumentException("Item name is required");
        }

        if (request.getStartingPrice() == null || request.getStartingPrice().compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Starting price must be greater than zero");
        }

        if (request.getStartTime() == null || request.getEndTime() == null) {
            throw new IllegalArgumentException("Start time and end time are required");
        }

        if (!request.getEndTime().isAfter(request.getStartTime())) {
            throw new IllegalArgumentException("Auction end time must be after start time");
        }

        // Trust authenticated identity from security context
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof Long currentUserId) {
            request.setSellerId(currentUserId);
        } else if (request.getSellerId() == null) {
            throw new IllegalArgumentException("Seller ID is required");
        }

        Auction auction = new Auction();
        auction.setItemName(request.getItemName().trim());
        auction.setDescription(request.getDescription() != null ? request.getDescription().trim() : "");
        auction.setStartingPrice(request.getStartingPrice());
        auction.setCurrentHighestBid(request.getStartingPrice());
        auction.setHighestBidder(null);
        auction.setSellerId(request.getSellerId());
        auction.setStartTime(request.getStartTime());
        auction.setEndTime(request.getEndTime());
        auction.setStatus(AuctionStatus.UPCOMING);

        Auction savedAuction = auctionRepository.save(auction);
        log.info("Created new auction id={}, itemName='{}', sellerId={}, startingPrice={}",
                savedAuction.getId(), savedAuction.getItemName(), savedAuction.getSellerId(), savedAuction.getStartingPrice());

        return convertToResponse(savedAuction);
    }

    public List<AuctionResponse> getAllAuctions() {
        return auctionRepository.findAll()
                .stream()
                .map(this::convertToResponse)
                .toList();
    }

    public List<AuctionResponse> getAuctionsBySeller(Long sellerId) {
        return auctionRepository.findBySellerId(sellerId)
                .stream()
                .map(this::convertToResponse)
                .toList();
    }

    public AuctionResponse getAuctionById(Long id) {
        Auction auction = findAuction(id);
        return convertToResponse(auction);
    }

    public AuctionResponse updateAuction(Long id, AuctionRequest request) {
        Auction auction = findAuction(id);
        checkOwnership(auction);

        if (auction.getStatus() != AuctionStatus.UPCOMING) {
            throw new IllegalStateException("Only UPCOMING auctions can be updated");
        }

        if (auction.getHighestBidder() != null || auction.getCurrentHighestBid().compareTo(auction.getStartingPrice()) > 0) {
            throw new IllegalStateException("Cannot edit auction once bidding has started");
        }

        if (request.getItemName() == null || request.getItemName().trim().isEmpty()) {
            throw new IllegalArgumentException("Item name is required");
        }

        if (request.getStartingPrice() == null || request.getStartingPrice().compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Starting price must be greater than zero");
        }

        if (request.getStartTime() == null || request.getEndTime() == null) {
            throw new IllegalArgumentException("Start time and end time are required");
        }

        if (!request.getEndTime().isAfter(request.getStartTime())) {
            throw new IllegalArgumentException("Auction end time must be after start time");
        }

        auction.setItemName(request.getItemName().trim());
        auction.setDescription(request.getDescription() != null ? request.getDescription().trim() : "");
        auction.setStartingPrice(request.getStartingPrice());
        auction.setCurrentHighestBid(request.getStartingPrice());
        auction.setHighestBidder(null);
        auction.setStartTime(request.getStartTime());
        auction.setEndTime(request.getEndTime());

        Auction updatedAuction = auctionRepository.save(auction);
        log.info("Updated auction id={}", id);
        return convertToResponse(updatedAuction);
    }

    public void deleteAuction(Long id) {
        Auction auction = findAuction(id);
        checkOwnership(auction);

        if (auction.getStatus() == AuctionStatus.ACTIVE) {
            throw new IllegalStateException("Active auction cannot be deleted while bidding is active");
        }

        if (auction.getHighestBidder() != null || auction.getCurrentHighestBid().compareTo(auction.getStartingPrice()) > 0) {
            throw new IllegalStateException("Cannot delete auction that has bids, active bidding, or payment records");
        }

        auctionRepository.delete(auction);
        log.info("Deleted auction id={}", id);
    }

    public AuctionResponse startAuction(Long id) {
        Auction auction = findAuction(id);
        checkOwnership(auction);

        if (auction.getStatus() != AuctionStatus.UPCOMING) {
            throw new IllegalStateException("Only UPCOMING auctions can be started");
        }

        auction.setStatus(AuctionStatus.ACTIVE);
        Auction savedAuction = auctionRepository.save(auction);
        log.info("Auction started: id={}, status={}", id, savedAuction.getStatus());
        return convertToResponse(savedAuction);
    }

    @Transactional
    public AuctionResponse closeAuction(Long id) {
        Auction auction = findAuction(id);
        checkOwnership(auction);

        if (auction.getStatus() == AuctionStatus.CLOSED) {
            throw new IllegalStateException("Auction is already closed");
        }

        if (auction.getStatus() != AuctionStatus.ACTIVE) {
            throw new IllegalStateException("Only ACTIVE auctions can be closed");
        }

        auction.setStatus(AuctionStatus.CLOSED);
        Auction savedAuction = auctionRepository.save(auction);

        log.info("Auction closed: id={}, highestBidder={}, winningAmount={}",
                id, savedAuction.getHighestBidder(), savedAuction.getCurrentHighestBid());

        // Automatic Winner-to-Payment Workflow (Phase 8)
        if (savedAuction.getHighestBidder() != null) {
            try {
                if (paymentClient != null) {
                    paymentClient.createPayment(new PaymentRequest(
                            savedAuction.getId(),
                            savedAuction.getHighestBidder(),
                            savedAuction.getCurrentHighestBid()
                    ));
                    log.info("Auto-cleared payment initiated for auction id={}, winner={}",
                            id, savedAuction.getHighestBidder());
                }
            } catch (Exception e) {
                log.error("Failed to automatically create payment for closed auction id={}: {}", id, e.getMessage());
            }
        } else {
            log.info("Auction id={} closed with no bids placed; no payment generated.", id);
        }

        return convertToResponse(savedAuction);
    }

    @Transactional
    public AuctionResponse updateHighestBid(Long id, BigDecimal amount, Long bidderId) {
        if (bidderId == null || bidderId <= 0) {
            throw new IllegalArgumentException("Invalid bidder ID: must be positive");
        }
        if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Bid amount must be greater than zero");
        }

        Auction auction = findAuction(id);

        if (auction.getStatus() != AuctionStatus.ACTIVE) {
            throw new IllegalStateException("Only ACTIVE auctions can receive bids");
        }

        // Seller Self-Bidding Prevention (Phase 6)
        if (auction.getSellerId().equals(bidderId)) {
            log.warn("Bid rejected: Seller id={} attempted to bid on their own auction id={}", bidderId, id);
            throw new IllegalArgumentException("Sellers cannot bid on their own auction");
        }

        validateAuctionTime(auction);

        if (amount.compareTo(auction.getCurrentHighestBid()) <= 0) {
            log.warn("Bid rejected for auction {}: amount {} not higher than current highest bid {}",
                    id, amount, auction.getCurrentHighestBid());
            throw new IllegalArgumentException("Bid must be higher than current highest bid");
        }

        auction.setCurrentHighestBid(amount);
        auction.setHighestBidder(bidderId);

        Auction savedAuction = auctionRepository.save(auction);
        log.info("New highest bid accepted: auction id={}, amount={}, bidderId={}, version={}",
                id, amount, bidderId, savedAuction.getVersion());

        return convertToResponse(savedAuction);
    }

    public AuctionStatus getAuctionStatus(Long id) {
        return findAuction(id).getStatus();
    }

    private void validateAuctionTime(Auction auction) {
        LocalDateTime now = LocalDateTime.now();

        if (now.isBefore(auction.getStartTime())) {
            throw new IllegalStateException("Auction has not started yet");
        }

        if (!now.isBefore(auction.getEndTime())) {
            throw new IllegalStateException("Auction has already closed");
        }
    }

    private void checkOwnership(Auction auction) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();

        if (authentication == null || authentication.getPrincipal() == null) {
            throw new SecurityException("User is not authenticated");
        }

        // Allow ADMIN role to manage any auction
        boolean isAdmin = authentication.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .anyMatch(a -> a.equalsIgnoreCase("ROLE_ADMIN") || a.equalsIgnoreCase("ADMIN"));

        if (isAdmin) {
            return;
        }

        Object principal = authentication.getPrincipal();
        Long currentUserId = null;
        if (principal instanceof Long l) {
            currentUserId = l;
        } else if (principal instanceof String s) {
            try {
                currentUserId = Long.parseLong(s);
            } catch (NumberFormatException ignored) {
            }
        }

        if (currentUserId == null || !auction.getSellerId().equals(currentUserId)) {
            throw new SecurityException("You are not the owner of this auction");
        }
    }

    private Auction findAuction(Long id) {
        return auctionRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Auction not found with id: " + id));
    }

    private AuctionResponse convertToResponse(Auction auction) {
        AuctionResponse response = new AuctionResponse();
        response.setId(auction.getId());
        response.setItemName(auction.getItemName());
        response.setDescription(auction.getDescription());
        response.setStartingPrice(auction.getStartingPrice());
        response.setCurrentHighestBid(auction.getCurrentHighestBid());
        response.setHighestBidder(auction.getHighestBidder());
        response.setSellerId(auction.getSellerId());
        response.setStartTime(auction.getStartTime());
        response.setEndTime(auction.getEndTime());
        response.setStatus(auction.getStatus());
        return response;
    }
}
