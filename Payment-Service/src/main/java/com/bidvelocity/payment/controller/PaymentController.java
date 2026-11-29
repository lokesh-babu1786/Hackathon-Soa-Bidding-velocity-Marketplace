package com.bidvelocity.payment.controller;

import com.bidvelocity.payment.dto.PaymentRequest;
import com.bidvelocity.payment.dto.PaymentResponse;
import com.bidvelocity.payment.service.PaymentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/payments")
@Tag(name = "Payments", description = "Winner clearance payment initialization, settlement processing, and lookup")
@SecurityRequirement(name = "bearerAuth")
public class PaymentController {

    private final PaymentService paymentService;

    public PaymentController(PaymentService paymentService) {
        this.paymentService = paymentService;
    }

    @PostMapping
    @Operation(summary = "Create a pending clearance payment for a closed auction")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "Payment created"),
            @ApiResponse(responseCode = "400", description = "Invalid payment request or auction mismatch"),
            @ApiResponse(responseCode = "401", description = "Unauthorized"),
            @ApiResponse(responseCode = "403", description = "Forbidden"),
            @ApiResponse(responseCode = "409", description = "Duplicate active payment")
    })
    public ResponseEntity<PaymentResponse> createPayment(
            @Valid @RequestBody PaymentRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(
                paymentService.createPayment(request)
        );
    }

    @PutMapping("/{paymentId}/process")
    @Operation(summary = "Process a pending payment to SUCCESS or FAILED")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Payment processed"),
            @ApiResponse(responseCode = "403", description = "Forbidden: winner or ADMIN required"),
            @ApiResponse(responseCode = "409", description = "Payment already finalized or concurrent update")
    })
    public ResponseEntity<PaymentResponse> processPayment(
            @PathVariable Long paymentId,
            @RequestParam(name = "outcome", required = false) String outcome) {
        return ResponseEntity.ok(
                paymentService.processPayment(paymentId, outcome)
        );
    }

    @GetMapping("/{paymentId}")
    @Operation(summary = "Get payment details by ID")
    public ResponseEntity<PaymentResponse> getPayment(
            @PathVariable Long paymentId) {
        return ResponseEntity.ok(
                paymentService.getPayment(paymentId)
        );
    }

    @GetMapping("/winner/{winnerId}")
    @Operation(summary = "Get payments belonging to a winner (owner or ADMIN)")
    public ResponseEntity<List<PaymentResponse>> getWinnerPayments(
            @PathVariable Long winnerId) {
        return ResponseEntity.ok(
                paymentService.getPaymentsByWinner(winnerId)
        );
    }

    @GetMapping("/auction/{auctionId}")
    @Operation(summary = "Get payments for an auction")
    public ResponseEntity<List<PaymentResponse>> getAuctionPayments(
            @PathVariable Long auctionId) {
        return ResponseEntity.ok(
                paymentService.getPaymentsByAuction(auctionId)
        );
    }

    @GetMapping("/admin/all")
    @Operation(summary = "List all marketplace payments (ADMIN only)")
    public ResponseEntity<List<PaymentResponse>> getAllPaymentsForAdmin() {
        return ResponseEntity.ok(paymentService.getAllPaymentsForAdmin());
    }
}
