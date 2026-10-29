package com.bidvelocity.payment.controller;

import com.bidvelocity.payment.dto.PaymentRequest;
import com.bidvelocity.payment.dto.PaymentResponse;
import com.bidvelocity.payment.service.PaymentService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/payments")
public class PaymentController {

    private final PaymentService paymentService;

    public PaymentController(PaymentService paymentService) {
        this.paymentService = paymentService;
    }

    @PostMapping
    public ResponseEntity<PaymentResponse> createPayment(
            @Valid @RequestBody PaymentRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(
                paymentService.createPayment(request)
        );
    }

    @PutMapping("/{paymentId}/process")
    public ResponseEntity<PaymentResponse> processPayment(
            @PathVariable Long paymentId) {
        return ResponseEntity.ok(
                paymentService.processPayment(paymentId)
        );
    }

    @GetMapping("/{paymentId}")
    public ResponseEntity<PaymentResponse> getPayment(
            @PathVariable Long paymentId) {
        return ResponseEntity.ok(
                paymentService.getPayment(paymentId)
        );
    }

    @GetMapping("/winner/{winnerId}")
    public ResponseEntity<List<PaymentResponse>> getWinnerPayments(
            @PathVariable Long winnerId) {
        return ResponseEntity.ok(
                paymentService.getPaymentsByWinner(winnerId)
        );
    }

    @GetMapping("/auction/{auctionId}")
    public ResponseEntity<List<PaymentResponse>> getAuctionPayments(
            @PathVariable Long auctionId) {
        return ResponseEntity.ok(
                paymentService.getPaymentsByAuction(auctionId)
        );
    }
}
