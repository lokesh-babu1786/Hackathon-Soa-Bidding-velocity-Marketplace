package com.bidvelocity.payment.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.math.BigDecimal;

public class PaymentRequest {

    @NotNull(message = "Auction ID is required")
    @Positive(message = "Auction ID must be positive")
    private Long auctionId;

    @NotNull(message = "Winner ID is required")
    @Positive(message = "Winner ID must be positive")
    private Long winnerId;

    @NotNull(message = "Amount is required")
    @Positive(message = "Amount must be greater than zero")
    private BigDecimal amount;

    public PaymentRequest() {
    }

    public PaymentRequest(Long auctionId, Long winnerId, BigDecimal amount) {
        this.auctionId = auctionId;
        this.winnerId = winnerId;
        this.amount = amount;
    }

    public Long getAuctionId() {
        return auctionId;
    }

    public void setAuctionId(Long auctionId) {
        this.auctionId = auctionId;
    }

    public Long getWinnerId() {
        return winnerId;
    }

    public void setWinnerId(Long winnerId) {
        this.winnerId = winnerId;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public void setAmount(BigDecimal amount) {
        this.amount = amount;
    }
}
