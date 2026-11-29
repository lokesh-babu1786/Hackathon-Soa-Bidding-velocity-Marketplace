package com.bidvelocity.bidding.service;

import com.bidvelocity.bidding.client.AuctionClient;
import com.bidvelocity.bidding.entity.BidCompensationOutbox;
import com.bidvelocity.bidding.repository.BidCompensationOutboxRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

@Component
public class BidCompensationScheduler {

    private static final Logger log = LoggerFactory.getLogger(BidCompensationScheduler.class);
    private static final int MAX_RETRIES = 10;

    private final BidCompensationOutboxRepository outboxRepository;
    private final AuctionClient auctionClient;

    public BidCompensationScheduler(
            BidCompensationOutboxRepository outboxRepository,
            AuctionClient auctionClient) {
        this.outboxRepository = outboxRepository;
        this.auctionClient = auctionClient;
    }

    @Scheduled(fixedDelayString = "${bidding.compensation.interval-ms:15000}")
    public void processPendingCompensations() {
        List<BidCompensationOutbox> pending = outboxRepository.findByStatusOrderByCreatedAtAsc("PENDING");
        for (BidCompensationOutbox event : pending) {
            try {
                auctionClient.revertHighestBid(
                        event.getAuctionId(),
                        event.getExpectedAmount(),
                        event.getExpectedBidderId(),
                        event.getPreviousAmount(),
                        event.getPreviousBidderId()
                );
                event.setStatus("COMPLETED");
                event.setLastAttemptAt(LocalDateTime.now());
                outboxRepository.save(event);
                log.info("Outbox compensation completed: outboxId={}, auctionId={}", event.getId(), event.getAuctionId());
            } catch (Exception ex) {
                int attempts = event.getRetryCount() + 1;
                event.setRetryCount(attempts);
                event.setLastAttemptAt(LocalDateTime.now());
                if (attempts >= MAX_RETRIES) {
                    event.setStatus("FAILED");
                }
                outboxRepository.save(event);
                log.warn("Outbox compensation retry #{} deferred for outboxId={}, auctionId={}: {}",
                        attempts, event.getId(), event.getAuctionId(), ex.getMessage());
            }
        }
    }
}
