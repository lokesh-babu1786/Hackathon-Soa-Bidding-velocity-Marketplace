package com.bidvelocity.bidding.repository;

import com.bidvelocity.bidding.entity.BidCompensationOutbox;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface BidCompensationOutboxRepository extends JpaRepository<BidCompensationOutbox, Long> {

    List<BidCompensationOutbox> findByStatusOrderByCreatedAtAsc(String status);
}
