package com.bidvelocity.payment.service;

import com.bidvelocity.payment.client.AuctionClient;
import com.bidvelocity.payment.dto.AuctionResponse;
import com.bidvelocity.payment.dto.PaymentRequest;
import com.bidvelocity.payment.dto.PaymentResponse;
import com.bidvelocity.payment.entity.Payment;
import com.bidvelocity.payment.exception.DuplicatePaymentException;
import com.bidvelocity.payment.repository.PaymentRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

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

        // Check for duplicate payment records for this auction
        List<Payment> existingPayments = paymentRepository.findByAuctionId(request.getAuctionId());
        boolean hasActivePayment = existingPayments.stream()
                .anyMatch(p -> !"FAILED".equalsIgnoreCase(p.getPaymentStatus()) && !"CANCELLED".equalsIgnoreCase(p.getPaymentStatus()));
        if (hasActivePayment) {
            log.warn("Duplicate payment creation attempted for auction #{}", request.getAuctionId());
            throw new DuplicatePaymentException("Payment record already exists for auction #" + request.getAuctionId());
        }

        // Verify auction state with AuctionClient
        try {
            AuctionResponse auction = auctionClient.getAuctionById(request.getAuctionId());
            if (auction != null) {
                if (auction.getStatus() != null && !"CLOSED".equalsIgnoreCase(auction.getStatus())) {
                    throw new IllegalStateException("Cannot create payment: Auction #" + request.getAuctionId() + " is not CLOSED (current: " + auction.getStatus() + ")");
                }
                if (auction.getHighestBidder() != null && !auction.getHighestBidder().equals(request.getWinnerId())) {
                    throw new IllegalArgumentException("Winner ID " + request.getWinnerId() + " does not match auction highest bidder " + auction.getHighestBidder());
                }
                if (auction.getCurrentHighestBid() != null && auction.getCurrentHighestBid().compareTo(request.getAmount()) != 0) {
                    throw new IllegalArgumentException("Payment amount " + request.getAmount() + " does not match auction highest bid " + auction.getCurrentHighestBid());
                }
            }
        } catch (DuplicatePaymentException | IllegalArgumentException | IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            log.warn("Auction verification skipped or unavailable for auction #{}: {}", request.getAuctionId(), e.getMessage());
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

        Payment saved = paymentRepository.save(payment);
        log.info("Created pending payment #{} for auction #{} (winner: {}, amount: {})",
                saved.getId(), saved.getAuctionId(), saved.getWinnerId(), saved.getAmount());

        return PaymentResponse.fromEntity(saved);
    }

    public PaymentResponse processPayment(Long paymentId) {
        Payment payment = paymentRepository.findById(paymentId)
                .orElseThrow(() -> new IllegalArgumentException("Payment #" + paymentId + " not found"));

        // Enforce ownership: only the winner or ADMIN can clear payment
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.isAuthenticated() && !"anonymousUser".equals(auth.getPrincipal())) {
            boolean isAdmin = auth.getAuthorities().stream()
                    .anyMatch(a -> a.getAuthority().equals("ROLE_ADMIN"));

            Long currentUserId = null;
            if (auth.getPrincipal() instanceof Long) {
                currentUserId = (Long) auth.getPrincipal();
            } else {
                try {
                    currentUserId = Long.parseLong(auth.getPrincipal().toString());
                } catch (NumberFormatException ignored) {
                }
            }

            if (!isAdmin && currentUserId != null && !currentUserId.equals(payment.getWinnerId())) {
                log.warn("User {} attempted to process payment #{} belonging to winner {}",
                        currentUserId, paymentId, payment.getWinnerId());
                throw new SecurityException("Forbidden: Only the auction winner (ID " + payment.getWinnerId() + ") or an administrator can process this payment");
            }
        }

        if ("SUCCESS".equalsIgnoreCase(payment.getPaymentStatus())) {
            log.info("Payment #{} has already been processed successfully", paymentId);
            return PaymentResponse.fromEntity(payment);
        }

        payment.setPaymentStatus("SUCCESS");
        Payment saved = paymentRepository.save(payment);
        log.info("Payment #{} successfully cleared with reference {}", saved.getId(), saved.getTransactionReference());

        return PaymentResponse.fromEntity(saved);
    }

    public PaymentResponse getPayment(Long paymentId) {
        Payment payment = paymentRepository.findById(paymentId)
                .orElseThrow(() -> new IllegalArgumentException("Payment #" + paymentId + " not found"));
        return PaymentResponse.fromEntity(payment);
    }

    public List<PaymentResponse> getPaymentsByWinner(Long winnerId) {
        return paymentRepository.findByWinnerId(winnerId).stream()
                .map(PaymentResponse::fromEntity)
                .collect(Collectors.toList());
    }

    public List<PaymentResponse> getPaymentsByAuction(Long auctionId) {
        return paymentRepository.findByAuctionId(auctionId).stream()
                .map(PaymentResponse::fromEntity)
                .collect(Collectors.toList());
    }
}
