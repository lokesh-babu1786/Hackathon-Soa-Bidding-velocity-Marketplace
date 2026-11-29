package com.bidvelocity.auction.repository;

import com.bidvelocity.auction.entity.Auction;
import com.bidvelocity.auction.entity.AuctionStatus;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.List;

public interface AuctionRepository extends JpaRepository<Auction, Long> {

    List<Auction> findByStatus(AuctionStatus status);

    List<Auction> findBySellerId(Long sellerId);

    List<Auction> findByStatusAndEndTimeLessThanEqual(AuctionStatus status, LocalDateTime endTime);

    List<Auction> findByStatusAndStartTimeLessThanEqualAndEndTimeGreaterThan(
            AuctionStatus status, LocalDateTime startTime, LocalDateTime endTime);
}
