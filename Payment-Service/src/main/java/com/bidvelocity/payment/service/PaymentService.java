package com.bidvelocity.payment.service;

import com.bidvelocity.payment.client.AuctionClient;
import com.bidvelocity.payment.dto.AuctionResponse;
import com.bidvelocity.payment.dto.PaymentRequest;
import com.bidvelocity.payment.dto.PaymentResponse;
import com.bidvelocity.payment.entity.Payment;
import com.bidvelocity.payment.exception.DuplicatePaymentException;
import com.bidvelocity.payment.repository.PaymentRepository;
import feign.FeignException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class PaymentService {

    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);

    private final PaymentRepository paymentRepository;
    private final AuctionClient auctionClient;

    public PaymentService(PaymentRepository paymentRepository, AuctionClient auctionClient) {
        this.paymentRepository = paymentRepository;
        this.auctionClient = auctionClient;
    }

    @Transactional
    public PaymentResponse createPayment(PaymentRequest request) {
        if (request.getWinnerId() == null || request.getWinnerId() <= 0) {
            throw new IllegalArgumentException("Invalid winner ID: Winner ID must be positive");
        }
        if (request.getAuctionId() == null || request.getAuctionId() <= 0) {
            throw new IllegalArgumentException("Invalid auction ID: Auction ID must be positive");
        }
        if (request.getAmount() == null || request.getAmount().compareTo(BigDecimal.ZERO) <= 0) {
            throw new IllegalArgumentException("Invalid amount: Amount must be greater than zero");
        }

        // Prevent duplicate active payment records for the same auction
        List<Payment> existingPayments = paymentRepository.findByAuctionId(request.getAuctionId());
        boolean hasActivePayment = existingPayments.stream()
                .anyMatch(p -> !"FAILED".equalsIgnoreCase(p.getPaymentStatus())
                        && !"CANCELLED".equalsIgnoreCase(p.getPaymentStatus()));
        if (hasActivePayment) {
            log.warn("Duplicate payment creation attempted for auction #{}", request.getAuctionId());
            throw new DuplicatePaymentException("Payment record already exists for auction #" + request.getAuctionId());
        }

        // Fail-closed auction verification: NEVER create payment if verification fails
        AuctionResponse auction;
        try {
            auction = auctionClient.getAuctionById(request.getAuctionId());
        } catch (FeignException e) {
            log.error("Auction verification failed via AuctionClient for auction #{}: status={}, msg={}",
                    request.getAuctionId(), e.status(), e.getMessage());
            throw e;
        } catch (Exception e) {
            log.error("Auction verification unavailable for auction #{}: {}", request.getAuctionId(), e.getMessage());
            throw new IllegalStateException("Auction verification failed for auction #" + request.getAuctionId() + ": " + e.getMessage(), e);
        }

        if (auction == null) {
            throw new IllegalStateException("Auction verification failed: Auction #" + request.getAuctionId() + " could not be retrieved");
        }

        if (auction.getStatus() == null || !"CLOSED".equalsIgnoreCase(auction.getStatus())) {
            throw new IllegalStateException("Cannot create payment: Auction #" + request.getAuctionId()
                    + " is not CLOSED (current: " + auction.getStatus() + ")");
        }

        if (auction.getHighestBidder() == null) {
            throw new IllegalStateException("Cannot create payment: Auction #" + request.getAuctionId() + " has no winner");
        }

        if (!auction.getHighestBidder().equals(request.getWinnerId())) {
            throw new IllegalArgumentException("Winner ID " + request.getWinnerId()
                    + " does not match auction highest bidder " + auction.getHighestBidder());
        }

        if (auction.getCurrentHighestBid() == null || auction.getCurrentHighestBid().compareTo(request.getAmount()) != 0) {
            throw new IllegalArgumentException("Payment amount " + request.getAmount()
                    + " does not match auction highest bid " + auction.getCurrentHighestBid());
        }

        // Caller must be internal service, ADMIN, or the verified auction winner
        Authentication auth = requireAuthenticatedCaller();
        if (!isAdminOrInternal(auth)) {
            Long currentUserId = extractUserId(auth);
            if (currentUserId == null || !currentUserId.equals(auction.getHighestBidder())) {
                log.warn("Unauthorized payment creation attempt by user={} for auction #{} (winner={})",
                        currentUserId, request.getAuctionId(), auction.getHighestBidder());
                throw new SecurityException("Forbidden: Only the auction winner or an administrator can initiate payment");
            }
        }

        Payment payment = new Payment();
        payment.setAuctionId(request.getAuctionId());
        payment.setWinnerId(request.getWinnerId());
        payment.setAmount(request.getAmount());
        payment.setPaymentDate(LocalDateTime.now());
        payment.setPaymentStatus("PENDING");
        payment.setTransactionReference(
                "TXN-" +
                request.getAuctionId() +
                "-" +
                UUID.randomUUID().toString().substring(0, 8).toUpperCase()
        );

        Payment saved;
        try {
            saved = paymentRepository.save(payment);
        } catch (DataIntegrityViolationException ex) {
            log.warn("Database unique constraint blocked duplicate active payment for auction #{}", request.getAuctionId());
            throw new DuplicatePaymentException("Payment record already exists for auction #" + request.getAuctionId());
        }
        log.info("Payment created: paymentId={}, auctionId={}, winnerId={}, amount={}",
                saved.getId(), saved.getAuctionId(), saved.getWinnerId(), saved.getAmount());

        return PaymentResponse.fromEntity(saved);
    }

    @Transactional(readOnly = true)
    public List<PaymentResponse> getAllPaymentsForAdmin() {
        Authentication auth = requireAuthenticatedCaller();
        if (!isAdminOrInternal(auth)) {
            throw new SecurityException("Forbidden: Only administrators can list all payments");
        }
        return paymentRepository.findAll().stream()
                .map(PaymentResponse::fromEntity)
                .collect(Collectors.toList());
    }

    @Transactional
    public PaymentResponse processPayment(Long paymentId) {
        return processPayment(paymentId, "SUCCESS");
    }

    @Transactional
    public PaymentResponse processPayment(Long paymentId, String outcome) {
        Payment payment = paymentRepository.findById(paymentId)
                .orElseThrow(() -> new IllegalArgumentException("Payment #" + paymentId + " not found"));

        // Strictly enforce ownership: only winner, ADMIN, or internal service can process payment
        Authentication auth = requireAuthenticatedCaller();
        if (!isAdminOrInternal(auth)) {
            Long currentUserId = extractUserId(auth);
            if (currentUserId == null || !currentUserId.equals(payment.getWinnerId())) {
                log.warn("User {} attempted to process payment #{} belonging to winner {}",
                        currentUserId, paymentId, payment.getWinnerId());
                throw new SecurityException("Forbidden: Only the auction winner (ID " + payment.getWinnerId()
                        + ") or an administrator can process this payment");
            }
        }

        // Prevent duplicate payment processing once finalized
        if (!"PENDING".equalsIgnoreCase(payment.getPaymentStatus())) {
            log.warn("Duplicate processing rejected for payment #{} with status {}", paymentId, payment.getPaymentStatus());
            throw new DuplicatePaymentException("Payment #" + paymentId + " is already finalized with status " + payment.getPaymentStatus());
        }

        String normalizedOutcome = (outcome == null || outcome.isBlank()) ? "SUCCESS" : outcome.trim().toUpperCase();
        if (!"SUCCESS".equals(normalizedOutcome) && !"FAILED".equals(normalizedOutcome)) {
            throw new IllegalArgumentException("Invalid payment outcome '" + outcome + "'. Allowed values: SUCCESS, FAILED");
        }

        payment.setPaymentStatus(normalizedOutcome);
        payment.setPaymentDate(LocalDateTime.now());
        Payment saved = paymentRepository.save(payment);
        if ("SUCCESS".equals(saved.getPaymentStatus())) {
            log.info("Payment successful: paymentId={}, status={}, reference={}",
                    saved.getId(), saved.getPaymentStatus(), saved.getTransactionReference());
        } else {
            log.warn("Payment processed with failure outcome: paymentId={}, status={}, reference={}",
                    saved.getId(), saved.getPaymentStatus(), saved.getTransactionReference());
        }

        return PaymentResponse.fromEntity(saved);
    }

    public PaymentResponse getPayment(Long paymentId) {
        Payment payment = paymentRepository.findById(paymentId)
                .orElseThrow(() -> new IllegalArgumentException("Payment #" + paymentId + " not found"));

        Authentication auth = requireAuthenticatedCaller();
        if (!isAdminOrInternal(auth)) {
            Long currentUserId = extractUserId(auth);
            if (currentUserId == null || !currentUserId.equals(payment.getWinnerId())) {
                log.warn("Unauthorized payment read by user={} for payment #{}", currentUserId, paymentId);
                throw new SecurityException("Forbidden: You are not authorized to view this payment");
            }
        }

        return PaymentResponse.fromEntity(payment);
    }

    public List<PaymentResponse> getPaymentsByWinner(Long winnerId) {
        Authentication auth = requireAuthenticatedCaller();
        if (!isAdminOrInternal(auth)) {
            Long currentUserId = extractUserId(auth);
            if (currentUserId == null || !currentUserId.equals(winnerId)) {
                log.warn("Unauthorized winner payment history read by user={} for winnerId={}", currentUserId, winnerId);
                throw new SecurityException("Forbidden: You can only view your own payment records");
            }
        }

        return paymentRepository.findByWinnerId(winnerId).stream()
                .map(PaymentResponse::fromEntity)
                .collect(Collectors.toList());
    }

    public List<PaymentResponse> getPaymentsByAuction(Long auctionId) {
        Authentication auth = requireAuthenticatedCaller();
        List<Payment> payments = paymentRepository.findByAuctionId(auctionId);

        if (isAdminOrInternal(auth)) {
            return payments.stream()
                    .map(PaymentResponse::fromEntity)
                    .collect(Collectors.toList());
        }

        Long currentUserId = extractUserId(auth);
        if (currentUserId == null) {
            throw new SecurityException("Forbidden: Valid user authentication is required");
        }

        if (!payments.isEmpty()) {
            List<Payment> ownedPayments = payments.stream()
                    .filter(p -> currentUserId.equals(p.getWinnerId()))
                    .collect(Collectors.toList());
            if (ownedPayments.isEmpty()) {
                log.warn("Unauthorized auction payment read by user={} for auction #{}", currentUserId, auctionId);
                throw new SecurityException("Forbidden: You are not authorized to view payments for auction #" + auctionId);
            }
            return ownedPayments.stream()
                    .map(PaymentResponse::fromEntity)
                    .collect(Collectors.toList());
        }

        // When no payment exists yet, verify caller is the auction winner (or seller)
        AuctionResponse auction = auctionClient.getAuctionById(auctionId);
        if (auction == null || (!currentUserId.equals(auction.getHighestBidder())
                && !currentUserId.equals(auction.getSellerId()))) {
            throw new SecurityException("Forbidden: You are not authorized to view payments for auction #" + auctionId);
        }

        return List.of();
    }

    private Authentication requireAuthenticatedCaller() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || "anonymousUser".equals(auth.getPrincipal())) {
            throw new SecurityException("Forbidden: Authentication is required");
        }
        return auth;
    }

    private boolean isAdminOrInternal(Authentication auth) {
        for (GrantedAuthority authority : auth.getAuthorities()) {
            String name = authority.getAuthority();
            if ("ROLE_ADMIN".equalsIgnoreCase(name)
                    || "ADMIN".equalsIgnoreCase(name)
                    || "ROLE_INTERNAL_SERVICE".equalsIgnoreCase(name)) {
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
}
