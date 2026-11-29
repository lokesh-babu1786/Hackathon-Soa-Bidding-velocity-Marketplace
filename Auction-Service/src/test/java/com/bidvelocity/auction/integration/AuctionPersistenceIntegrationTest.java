package com.bidvelocity.auction.integration;

import com.bidvelocity.auction.entity.Auction;
import com.bidvelocity.auction.entity.AuctionStatus;
import com.bidvelocity.auction.repository.AuctionRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
@Transactional
class AuctionPersistenceIntegrationTest {

    @Autowired
    private AuctionRepository auctionRepository;

    @Autowired
    private EntityManager entityManager;

    @Test
    @DisplayName("PostgreSQL persistence initializes @Version and increments on highest-bid update")
    void testDatabasePersistenceAndOptimisticVersionIncrement() {
        Auction auction = new Auction();
        auction.setItemName("Integration Test Watch");
        auction.setDescription("Verified via Spring Data JPA and PostgreSQL");
        auction.setImageUrl("https://images.example.com/watch.jpg");
        auction.setStartingPrice(new BigDecimal("10000.00"));
        auction.setCurrentHighestBid(new BigDecimal("10000.00"));
        auction.setSellerId(777L);
        auction.setStartTime(LocalDateTime.now().minusMinutes(10));
        auction.setEndTime(LocalDateTime.now().plusHours(2));
        auction.setStatus(AuctionStatus.ACTIVE);

        Auction saved = auctionRepository.saveAndFlush(auction);
        assertNotNull(saved.getId());
        assertNotNull(saved.getVersion());
        Long initialVersion = saved.getVersion();

        saved.setCurrentHighestBid(new BigDecimal("12500.00"));
        saved.setHighestBidder(888L);
        Auction updated = auctionRepository.saveAndFlush(saved);
        entityManager.refresh(updated);

        assertEquals(new BigDecimal("12500.00"), updated.getCurrentHighestBid());
        assertEquals(888L, updated.getHighestBidder());
        assertTrue(updated.getVersion() > initialVersion, "Optimistic locking @Version must increment on update");
    }
}
