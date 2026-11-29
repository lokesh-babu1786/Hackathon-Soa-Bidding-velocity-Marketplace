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
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;

@Service
public class AuctionService {

    public static final BigDecimal MINIMUM_BID_INCREMENT = new BigDecimal("1000.00");

    private static final Logger log = LoggerFactory.getLogger(AuctionService.class);

    private final AuctionRepository auctionRepository;
    private final PaymentClient paymentClient;

    public AuctionService(
            AuctionRepository auctionRepository,
            @Autowired(required = false) PaymentClient paymentClient) {
        this.auctionRepository = auctionRepository;
        this.paymentClient = paymentClient;
    }

    @Transactional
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
        Long currentUserId = extractCurrentUserId(SecurityContextHolder.getContext().getAuthentication());
        if (currentUserId != null) {
            request.setSellerId(currentUserId);
        } else if (request.getSellerId() == null) {
            throw new IllegalArgumentException("Seller ID is required");
        }

        Auction auction = new Auction();
        auction.setItemName(request.getItemName().trim());
        auction.setDescription(request.getDescription() != null ? request.getDescription().trim() : "");
        auction.setImageUrl(request.getImageUrl() != null && !request.getImageUrl().trim().isEmpty()
                ? request.getImageUrl().trim()
                : null);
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
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.isAuthenticated()) {
            boolean isAdminOrInternal = hasAnyAuthority(authentication, "ROLE_ADMIN", "ADMIN", "ROLE_INTERNAL_SERVICE");
            Long currentUserId = extractCurrentUserId(authentication);
            if (!isAdminOrInternal && (currentUserId == null || !currentUserId.equals(sellerId))) {
                throw new SecurityException("You are not authorized to view another seller's listings");
            }
        }
        return auctionRepository.findBySellerId(sellerId)
                .stream()
                .map(this::convertToResponse)
                .toList();
    }

    public AuctionResponse getAuctionById(Long id) {
        Auction auction = findAuction(id);
        return convertToResponse(auction);
    }

    @Transactional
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
        if (request.getImageUrl() != null) {
            auction.setImageUrl(request.getImageUrl().trim().isEmpty() ? null : request.getImageUrl().trim());
        }
        auction.setStartingPrice(request.getStartingPrice());
        auction.setCurrentHighestBid(request.getStartingPrice());
        auction.setHighestBidder(null);
        auction.setStartTime(request.getStartTime());
        auction.setEndTime(request.getEndTime());

        Auction updatedAuction = auctionRepository.save(auction);
        log.info("Updated auction id={}", id);
        return convertToResponse(updatedAuction);
    }

    @Transactional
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

    @Transactional
    public AuctionResponse startAuction(Long id) {
        Auction auction = findAuction(id);
        checkOwnership(auction);

        if (auction.getStatus() != AuctionStatus.UPCOMING) {
            throw new IllegalStateException("Only UPCOMING auctions can be started");
        }

        if (!LocalDateTime.now().isBefore(auction.getEndTime())) {
            throw new IllegalStateException("Cannot start auction after its scheduled end time");
        }

        auction.setStatus(AuctionStatus.ACTIVE);
        Auction savedAuction = auctionRepository.save(auction);
        log.info("Auction started: id={}, status={}", id, savedAuction.getStatus());
        return convertToResponse(savedAuction);
    }

    /**
     * Closes an active auction idempotently and initiates winner clearance payment if a winner exists.
     * Intentionally not wrapped in an outer DB transaction so CLOSED state commits before calling Payment-Service.
     */
    public AuctionResponse closeAuction(Long id) {
        Auction auction = findAuction(id);
        checkOwnership(auction);

        // Idempotent close: already closed auctions return immediately without creating duplicate payments
        if (auction.getStatus() == AuctionStatus.CLOSED) {
            log.info("Idempotent close requested for already CLOSED auction id={}", id);
            return convertToResponse(auction);
        }

        if (auction.getStatus() != AuctionStatus.ACTIVE) {
            throw new IllegalStateException("Only ACTIVE auctions can be closed");
        }

        return finalizeAuctionClosure(auction);
    }

    @Scheduled(fixedDelayString = "${auction.scheduler.start-interval-ms:15000}")
    public void activateScheduledAuctions() {
        LocalDateTime now = LocalDateTime.now();
        List<Auction> dueAuctions = auctionRepository
                .findByStatusAndStartTimeLessThanEqualAndEndTimeGreaterThan(AuctionStatus.UPCOMING, now, now);
        for (Auction auction : dueAuctions) {
            try {
                activateSingleScheduledAuction(auction, now);
            } catch (Exception e) {
                log.warn("Scheduled auto-start skipped/deferred for auction id={}: {}", auction.getId(), e.getMessage());
            }
        }
    }

    @Transactional
    protected void activateSingleScheduledAuction(Auction auction, LocalDateTime now) {
        if (auction.getStatus() != AuctionStatus.UPCOMING) {
            return;
        }
        if (now.isBefore(auction.getStartTime()) || !now.isBefore(auction.getEndTime())) {
            return;
        }
        auction.setStatus(AuctionStatus.ACTIVE);
        auctionRepository.save(auction);
        log.info("Auto-started scheduled auction id={} (startTime={})", auction.getId(), auction.getStartTime());
    }

    @Scheduled(fixedDelayString = "${auction.scheduler.close-interval-ms:15000}")
    public void closeExpiredAuctions() {
        LocalDateTime now = LocalDateTime.now();
        List<Auction> expiredAuctions = auctionRepository.findByStatusAndEndTimeLessThanEqual(AuctionStatus.ACTIVE, now);
        for (Auction auction : expiredAuctions) {
            if (!now.isBefore(auction.getEndTime()) && auction.getStatus() == AuctionStatus.ACTIVE) {
                try {
                    log.info("Auto-closing expired auction id={} (endTime={})", auction.getId(), auction.getEndTime());
                    finalizeAuctionClosure(auction);
                } catch (Exception e) {
                    log.warn("Scheduled auto-close skipped/deferred for auction id={}: {}", auction.getId(), e.getMessage());
                }
            }
        }
    }

    private AuctionResponse finalizeAuctionClosure(Auction auction) {
        auction.setStatus(AuctionStatus.CLOSED);
        Auction savedAuction = auctionRepository.save(auction);

        log.info("Auction closed: id={}, status={}", savedAuction.getId(), savedAuction.getStatus());

        // Automatic Winner-to-Payment Workflow (Phase 8) executed after CLOSED status is persisted
        if (savedAuction.getHighestBidder() != null) {
            log.info("Winner determined: auctionId={}, winnerId={}, winningAmount={}",
                    savedAuction.getId(), savedAuction.getHighestBidder(), savedAuction.getCurrentHighestBid());
            try {
                if (paymentClient != null) {
                    paymentClient.createPayment(new PaymentRequest(
                            savedAuction.getId(),
                            savedAuction.getHighestBidder(),
                            savedAuction.getCurrentHighestBid()
                    ));
                    log.info("Auto-cleared payment initiated for auction id={}, winner={}",
                            savedAuction.getId(), savedAuction.getHighestBidder());
                }
            } catch (Exception e) {
                log.error("Failed to automatically create payment for closed auction id={}: {}",
                        savedAuction.getId(), e.getMessage());
            }
        } else {
            log.info("Auction id={} closed with no bids placed; no payment generated.", savedAuction.getId());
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

        BigDecimal minimumAllowedBid = auction.getCurrentHighestBid().add(MINIMUM_BID_INCREMENT);
        if (amount.compareTo(minimumAllowedBid) < 0) {
            log.warn("Bid rejected for auction {}: amount {} below minimum required bid {}",
                    id, amount, minimumAllowedBid);
            throw new IllegalArgumentException(
                    "Bid must be at least ₹1,000 higher than current highest bid (minimum: " + minimumAllowedBid + ")");
        }

        auction.setCurrentHighestBid(amount);
        auction.setHighestBidder(bidderId);

        Auction savedAuction = auctionRepository.save(auction);
        log.info("New highest bid accepted: auction id={}, amount={}, bidderId={}, version={}",
                id, amount, bidderId, savedAuction.getVersion());

        return convertToResponse(savedAuction);
    }

    @Transactional
    public AuctionResponse revertHighestBid(
            Long id,
            BigDecimal expectedAmount,
            Long expectedBidderId,
            BigDecimal previousAmount,
            Long previousBidderId) {
        Auction auction = findAuction(id);
        if (auction.getCurrentHighestBid() != null
                && expectedAmount != null
                && auction.getCurrentHighestBid().compareTo(expectedAmount) == 0
                && Objects.equals(auction.getHighestBidder(), expectedBidderId)) {
            BigDecimal restoredAmount = previousAmount != null ? previousAmount : auction.getStartingPrice();
            auction.setCurrentHighestBid(restoredAmount);
            auction.setHighestBidder(previousBidderId);
            Auction saved = auctionRepository.save(auction);
            log.warn("Compensated auction id={} highest bid back to amount={}, bidderId={}",
                    id, restoredAmount, previousBidderId);
            return convertToResponse(saved);
        }
        log.info("Skipped compensation for auction id={}: current highest bid was already superseded", id);
        return convertToResponse(auction);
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

        if (hasAnyAuthority(authentication, "ROLE_ADMIN", "ADMIN")) {
            return;
        }

        Long currentUserId = extractCurrentUserId(authentication);
        if (currentUserId == null || !auction.getSellerId().equals(currentUserId)) {
            throw new SecurityException("You are not the owner of this auction");
        }
    }

    private boolean hasAnyAuthority(Authentication authentication, String... expected) {
        for (GrantedAuthority authority : authentication.getAuthorities()) {
            String name = authority.getAuthority();
            for (String target : expected) {
                if (target.equalsIgnoreCase(name)) {
                    return true;
                }
            }
        }
        return false;
    }

    private Long extractCurrentUserId(Authentication authentication) {
        if (authentication == null || authentication.getPrincipal() == null) {
            return null;
        }
        Object principal = authentication.getPrincipal();
        if (principal instanceof Long l) {
            return l;
        }
        if (principal instanceof String s) {
            try {
                return Long.parseLong(s);
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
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
        response.setImageUrl(auction.getImageUrl());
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
