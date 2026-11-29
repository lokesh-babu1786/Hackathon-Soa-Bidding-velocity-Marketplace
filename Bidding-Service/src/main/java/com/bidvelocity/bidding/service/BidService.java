package com.bidvelocity.bidding.service;

import com.bidvelocity.bidding.client.AuctionClient;
import com.bidvelocity.bidding.dto.AuctionResponse;
import com.bidvelocity.bidding.dto.BidRequest;
import com.bidvelocity.bidding.dto.BidResponse;
import com.bidvelocity.bidding.entity.Bid;
import com.bidvelocity.bidding.entity.BidCompensationOutbox;
import com.bidvelocity.bidding.repository.BidCompensationOutboxRepository;
import com.bidvelocity.bidding.repository.BidRepository;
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
public class BidService {

    public static final BigDecimal MINIMUM_BID_INCREMENT = new BigDecimal("1000.00");

    private static final Logger log = LoggerFactory.getLogger(BidService.class);

    private final BidRepository bidRepository;
    private final AuctionClient auctionClient;
    private final BidCompensationOutboxRepository outboxRepository;

    @Autowired
    public BidService(
            BidRepository bidRepository,
            AuctionClient auctionClient,
            @Autowired(required = false) BidCompensationOutboxRepository outboxRepository) {
        this.bidRepository = bidRepository;
        this.auctionClient = auctionClient;
        this.outboxRepository = outboxRepository;
    }

    public BidService(BidRepository bidRepository, AuctionClient auctionClient) {
        this(bidRepository, auctionClient, null);
    }

    public BidResponse placeBid(BidRequest request) {
        if (request.getAuctionId() == null || request.getAuctionId() <= 0) {
            throw new IllegalArgumentException("Invalid auction ID: Auction ID must be positive");
        }
        if (request.getAmount() == null || request.getAmount().compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Bid amount must be greater than zero");
        }

        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.isAuthenticated()) {
            if (hasRole(auth, "ROLE_SELLER")) {
                throw new SecurityException("Forbidden: Seller accounts cannot place bids");
            }
            Long currentUserId = extractUserId(auth);
            if (currentUserId != null) {
                if (request.getBidderId() != null && !request.getBidderId().equals(currentUserId)) {
                    log.warn("Bidder ID mismatch: token user={}, requested bidderId={}", currentUserId, request.getBidderId());
                }
                request.setBidderId(currentUserId);
            }
        }

        if (request.getBidderId() == null || request.getBidderId() <= 0) {
            throw new IllegalArgumentException("Invalid bidder ID: Bidder ID must be positive");
        }

        log.info("Bid received: auctionId={}, bidderId={}, amount={}",
                request.getAuctionId(), request.getBidderId(), request.getAmount());

        // Step 1: Verify auction exists, is active within its time window, and caller is not seller
        AuctionResponse auction = auctionClient.getAuction(request.getAuctionId());
        if (auction == null) {
            throw new IllegalArgumentException("Auction not found with id: " + request.getAuctionId());
        }

        if (auction.getSellerId() != null && auction.getSellerId().equals(request.getBidderId())) {
            log.warn("Self-bidding rejected: seller {} attempted to bid on auction {}", request.getBidderId(), request.getAuctionId());
            throw new IllegalArgumentException("Sellers cannot bid on their own auction");
        }

        if (auction.getStatus() != null && !"ACTIVE".equalsIgnoreCase(auction.getStatus())) {
            throw new IllegalStateException("Only ACTIVE auctions can receive bids");
        }

        LocalDateTime now = LocalDateTime.now();
        if (auction.getStartTime() != null && now.isBefore(auction.getStartTime())) {
            throw new IllegalStateException("Auction has not started yet");
        }
        if (auction.getEndTime() != null && !now.isBefore(auction.getEndTime())) {
            throw new IllegalStateException("Auction has already closed");
        }

        if (auction.getCurrentHighestBid() != null) {
            BigDecimal minimumAllowedBid = auction.getCurrentHighestBid().add(MINIMUM_BID_INCREMENT);
            if (request.getAmount().compareTo(minimumAllowedBid) < 0) {
                log.warn("Bid rejected locally for auctionId={}: amount={} below minimumRequiredBid={}",
                        request.getAuctionId(), request.getAmount(), minimumAllowedBid);
                throw new IllegalArgumentException(
                        "Bid must be at least ₹1,000 higher than current highest bid (minimum: " + minimumAllowedBid + ")");
            }
        }

        BigDecimal previousHighestBid = auction.getCurrentHighestBid();
        Long previousHighestBidder = auction.getHighestBidder();

        log.info("Auction validated for bid: auctionId={}, currentHighestBid={}",
                request.getAuctionId(), previousHighestBid);

        // Step 2: Update highest bid in Auction-Service (triggers optimistic locking & server-side checks)
        auctionClient.updateHighestBid(
                request.getAuctionId(),
                request.getAmount(),
                request.getBidderId()
        );

        // Step 3: Persist valid bid in Bidding-Service; execute Saga compensation if persistence fails
        Bid bid = new Bid();
        bid.setAuctionId(request.getAuctionId());
        bid.setBidderId(request.getBidderId());
        bid.setAmount(request.getAmount());
        bid.setBidTime(LocalDateTime.now());
        bid.setStatus("VALID");

        Bid savedBid;
        try {
            savedBid = bidRepository.save(bid);
        } catch (RuntimeException persistenceEx) {
            log.error("Bid persistence failed after Auction-Service update for auctionId={}, initiating compensation: {}",
                    request.getAuctionId(), persistenceEx.getMessage());
            compensateAuctionHighestBid(
                    request.getAuctionId(),
                    request.getAmount(),
                    request.getBidderId(),
                    previousHighestBid,
                    previousHighestBidder
            );
            throw persistenceEx;
        }

        log.info("New highest bid recorded: bidId={}, auctionId={}, bidderId={}, amount={}",
                savedBid.getId(), savedBid.getAuctionId(), savedBid.getBidderId(), savedBid.getAmount());

        return convertToResponse(savedBid);
    }

    private void compensateAuctionHighestBid(
            Long auctionId,
            BigDecimal expectedAmount,
            Long expectedBidderId,
            BigDecimal previousAmount,
            Long previousBidderId) {
        try {
            auctionClient.revertHighestBid(auctionId, expectedAmount, expectedBidderId, previousAmount, previousBidderId);
            log.info("Saga compensation succeeded for auctionId={}", auctionId);
        } catch (Exception compEx) {
            log.error("Immediate Saga compensation failed for auctionId={}: {}", auctionId, compEx.getMessage());
            if (outboxRepository != null) {
                try {
                    BidCompensationOutbox outbox = new BidCompensationOutbox();
                    outbox.setAuctionId(auctionId);
                    outbox.setExpectedAmount(expectedAmount);
                    outbox.setExpectedBidderId(expectedBidderId);
                    outbox.setPreviousAmount(previousAmount);
                    outbox.setPreviousBidderId(previousBidderId);
                    outbox.setStatus("PENDING");
                    outbox.setCreatedAt(LocalDateTime.now());
                    outboxRepository.save(outbox);
                    log.info("Recorded pending compensation outbox entry for auctionId={}", auctionId);
                } catch (Exception outboxEx) {
                    log.error("Failed to record compensation outbox for auctionId={}: {}", auctionId, outboxEx.getMessage());
                }
            }
        }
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
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || "anonymousUser".equals(auth.getPrincipal())) {
            throw new SecurityException("Authentication is required to view bidder history");
        }

        boolean isAdmin = hasRole(auth, "ROLE_ADMIN") || hasRole(auth, "ADMIN");
        Long currentUserId = extractUserId(auth);

        if (!isAdmin && (currentUserId == null || !currentUserId.equals(bidderId))) {
            log.warn("Unauthorized bid history access: caller={} attempted to read bidderId={}", currentUserId, bidderId);
            throw new SecurityException("Forbidden: You are not authorized to view another bidder's bid history");
        }

        return bidRepository
                .findByBidderId(bidderId)
                .stream()
                .map(this::convertToResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<BidResponse> getAllBidsForAdmin() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || (!hasRole(auth, "ROLE_ADMIN") && !hasRole(auth, "ADMIN"))) {
            throw new SecurityException("Forbidden: Only administrators can view all marketplace bids");
        }
        return bidRepository.findAll().stream()
                .map(this::convertToResponse)
                .toList();
    }

    private boolean hasRole(Authentication auth, String targetRole) {
        for (GrantedAuthority authority : auth.getAuthorities()) {
            if (targetRole.equalsIgnoreCase(authority.getAuthority())) {
                return true;
            }
        }
        return false;
    }

    private Long extractUserId(Authentication auth) {
        Object principal = auth.getPrincipal();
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
