package com.bidvelocity.auction.integration;

import com.bidvelocity.auction.entity.Auction;
import com.bidvelocity.auction.entity.AuctionStatus;
import com.bidvelocity.auction.repository.AuctionRepository;
import com.bidvelocity.auction.security.JwtAuthenticationFilter;
import com.bidvelocity.auction.security.JwtService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.dao.OptimisticLockingFailureException;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ConcurrentBiddingPostgresIntegrationTest {

    @LocalServerPort
    private int port;

    @Autowired
    private AuctionRepository auctionRepository;

    @Autowired
    private JwtService jwtService;

    private Auction createTempActiveAuction(BigDecimal startingPrice) {
        Auction auction = new Auction();
        auction.setItemName("Concurrent PG Test Item");
        auction.setDescription("Phase 29 PostgreSQL optimistic lock test");
        auction.setStartingPrice(startingPrice);
        auction.setCurrentHighestBid(startingPrice);
        auction.setHighestBidder(null);
        auction.setSellerId(1001L);
        auction.setStartTime(LocalDateTime.now().minusMinutes(10));
        auction.setEndTime(LocalDateTime.now().plusHours(2));
        auction.setStatus(AuctionStatus.ACTIVE);
        return auctionRepository.saveAndFlush(auction);
    }

    @Test
    @DisplayName("Real PostgreSQL @Version optimistic lock rejects stale concurrent update")
    void realPostgresOptimisticLockingConflict() throws Exception {
        Auction created = createTempActiveAuction(new BigDecimal("10000.00"));
        Long auctionId = created.getId();

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CyclicBarrier bothLoaded = new CyclicBarrier(2);
        try {
            Callable<Boolean> task1 = () -> {
                Auction a = auctionRepository.findById(auctionId).orElseThrow();
                bothLoaded.await(10, TimeUnit.SECONDS);
                a.setCurrentHighestBid(new BigDecimal("12000.00"));
                a.setHighestBidder(2001L);
                try {
                    auctionRepository.saveAndFlush(a);
                    return true;
                } catch (OptimisticLockingFailureException ex) {
                    return false;
                }
            };
            Callable<Boolean> task2 = () -> {
                Auction a = auctionRepository.findById(auctionId).orElseThrow();
                bothLoaded.await(10, TimeUnit.SECONDS);
                a.setCurrentHighestBid(new BigDecimal("13000.00"));
                a.setHighestBidder(2002L);
                try {
                    auctionRepository.saveAndFlush(a);
                    return true;
                } catch (OptimisticLockingFailureException ex) {
                    return false;
                }
            };

            Future<Boolean> f1 = pool.submit(task1);
            Future<Boolean> f2 = pool.submit(task2);
            boolean r1 = f1.get(15, TimeUnit.SECONDS);
            boolean r2 = f2.get(15, TimeUnit.SECONDS);

            assertTrue(r1 ^ r2, "Exactly one detached update must commit and the stale version must fail with OptimisticLockingFailureException");
            Auction persisted = auctionRepository.findById(auctionId).orElseThrow();
            assertEquals(1L, persisted.getVersion().longValue());
            if (r1) {
                assertEquals(new BigDecimal("12000.00"), persisted.getCurrentHighestBid());
                assertEquals(2001L, persisted.getHighestBidder());
            } else {
                assertEquals(new BigDecimal("13000.00"), persisted.getCurrentHighestBid());
                assertEquals(2002L, persisted.getHighestBidder());
            }
        } finally {
            pool.shutdownNow();
            auctionRepository.deleteById(auctionId);
        }
    }

    @Test
    @DisplayName("Simultaneous HTTP PUT /highest-bid requests preserve highest bid and return 409/400/200 cleanly")
    void simultaneousHttpBidRequestsAndConflictHandling() throws Exception {
        Auction created = createTempActiveAuction(new BigDecimal("10000.00"));
        Long auctionId = created.getId();

        HttpClient client = HttpClient.newHttpClient();
        String internalToken = jwtService.generateInternalServiceToken("BIDDING-SERVICE");
        ExecutorService pool = Executors.newFixedThreadPool(5);
        CountDownLatch ready = new CountDownLatch(5);
        CountDownLatch fire = new CountDownLatch(1);

        record BidOutcome(int status, BigDecimal amount, Long bidderId) {}

        try {
            // Also test < 1000 minimum increment returns 400
            HttpRequest belowMinReq = HttpRequest.newBuilder()
                    .uri(URI.create("http://localhost:" + port + "/auctions/" + auctionId + "/highest-bid?amount=10500.00&bidderId=3000"))
                    .header(JwtAuthenticationFilter.INTERNAL_SERVICE_HEADER, internalToken)
                    .PUT(HttpRequest.BodyPublishers.noBody())
                    .build();
            HttpResponse<String> belowMinResp = client.send(belowMinReq, HttpResponse.BodyHandlers.ofString());
            assertEquals(400, belowMinResp.statusCode());

            List<BigDecimal> bidAmounts = List.of(
                    new BigDecimal("12000.00"),
                    new BigDecimal("13500.00"),
                    new BigDecimal("15000.00"),
                    new BigDecimal("16500.00"),
                    new BigDecimal("18000.00")
            );
            List<Future<BidOutcome>> futures = new ArrayList<>();
            for (int i = 0; i < bidAmounts.size(); i++) {
                final BigDecimal amt = bidAmounts.get(i);
                final long bidderId = 3001L + i;
                futures.add(pool.submit(() -> {
                    HttpRequest req = HttpRequest.newBuilder()
                            .uri(URI.create("http://localhost:" + port + "/auctions/" + auctionId
                                    + "/highest-bid?amount=" + amt + "&bidderId=" + bidderId))
                            .header(JwtAuthenticationFilter.INTERNAL_SERVICE_HEADER, internalToken)
                            .PUT(HttpRequest.BodyPublishers.noBody())
                            .build();
                    ready.countDown();
                    fire.await(10, TimeUnit.SECONDS);
                    HttpResponse<String> resp = client.send(req, HttpResponse.BodyHandlers.ofString());
                    return new BidOutcome(resp.statusCode(), amt, bidderId);
                }));
            }

            assertTrue(ready.await(10, TimeUnit.SECONDS));
            fire.countDown();

            BigDecimal maxAccepted = BigDecimal.ZERO;
            Long expectedWinner = null;
            int acceptedCount = 0;
            for (Future<BidOutcome> f : futures) {
                BidOutcome o = f.get(15, TimeUnit.SECONDS);
                assertTrue(o.status() == 200 || o.status() == 400 || o.status() == 409,
                        "Unexpected HTTP status under concurrency: " + o.status());
                if (o.status() == 200) {
                    acceptedCount++;
                    if (o.amount().compareTo(maxAccepted) > 0) {
                        maxAccepted = o.amount();
                        expectedWinner = o.bidderId();
                    }
                }
            }

            assertTrue(acceptedCount >= 1, "At least one simultaneous valid bid must succeed");
            Auction finalAuction = auctionRepository.findById(auctionId).orElseThrow();
            assertEquals(0, maxAccepted.compareTo(finalAuction.getCurrentHighestBid()),
                    "Final PostgreSQL highest bid must match highest accepted HTTP bid");
            assertEquals(expectedWinner, finalAuction.getHighestBidder());
        } finally {
            pool.shutdownNow();
            auctionRepository.deleteById(auctionId);
        }
    }
}
