package com.bidvelocity.bidding.entity;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Entity
@Table(
        name = "bid_compensation_outbox",
        indexes = {
                @Index(name = "idx_bid_outbox_status", columnList = "status"),
                @Index(name = "idx_bid_outbox_auction_id", columnList = "auction_id")
        }
)
public class BidCompensationOutbox {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private Long auctionId;

    @Column(nullable = false, precision = 15, scale = 2)
    private BigDecimal expectedAmount;

    @Column(nullable = false)
    private Long expectedBidderId;

    @Column(precision = 15, scale = 2)
    private BigDecimal previousAmount;

    private Long previousBidderId;

    @Column(nullable = false, length = 30)
    private String status;

    @Column(nullable = false)
    private int retryCount = 0;

    @Column(nullable = false)
    private LocalDateTime createdAt;

    private LocalDateTime lastAttemptAt;

    public BidCompensationOutbox() {
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getAuctionId() {
        return auctionId;
    }

    public void setAuctionId(Long auctionId) {
        this.auctionId = auctionId;
    }

    public BigDecimal getExpectedAmount() {
        return expectedAmount;
    }

    public void setExpectedAmount(BigDecimal expectedAmount) {
        this.expectedAmount = expectedAmount;
    }

    public Long getExpectedBidderId() {
        return expectedBidderId;
    }

    public void setExpectedBidderId(Long expectedBidderId) {
        this.expectedBidderId = expectedBidderId;
    }

    public BigDecimal getPreviousAmount() {
        return previousAmount;
    }

    public void setPreviousAmount(BigDecimal previousAmount) {
        this.previousAmount = previousAmount;
    }

    public Long getPreviousBidderId() {
        return previousBidderId;
    }

    public void setPreviousBidderId(Long previousBidderId) {
        this.previousBidderId = previousBidderId;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public int getRetryCount() {
        return retryCount;
    }

    public void setRetryCount(int retryCount) {
        this.retryCount = retryCount;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public LocalDateTime getLastAttemptAt() {
        return lastAttemptAt;
    }

    public void setLastAttemptAt(LocalDateTime lastAttemptAt) {
        this.lastAttemptAt = lastAttemptAt;
    }
}
