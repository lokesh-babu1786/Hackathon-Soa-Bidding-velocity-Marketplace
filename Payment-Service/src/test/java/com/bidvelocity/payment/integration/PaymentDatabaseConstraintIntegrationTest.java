package com.bidvelocity.payment.integration;

import com.bidvelocity.payment.entity.Payment;
import com.bidvelocity.payment.repository.PaymentRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
class PaymentDatabaseConstraintIntegrationTest {

    @Autowired
    private PaymentRepository paymentRepository;

    @Test
    @DisplayName("PostgreSQL uk_payments_active_auction prevents duplicate active payments while allowing FAILED recovery")
    void postgresPartialUniqueIndexBlocksConcurrentDuplicatesAndAllowsFailedRecovery() {
        long testAuctionId = 900_000L + (System.currentTimeMillis() % 90_000L);
        List<Long> createdIds = new ArrayList<>();

        try {
            Payment first = new Payment();
            first.setAuctionId(testAuctionId);
            first.setWinnerId(55L);
            first.setAmount(new BigDecimal("15000.00"));
            first.setPaymentDate(LocalDateTime.now());
            first.setPaymentStatus("PENDING");
            first.setTransactionReference("TXN-TEST-" + UUID.randomUUID().toString().substring(0, 8));
            Payment savedFirst = paymentRepository.saveAndFlush(first);
            createdIds.add(savedFirst.getId());

            // Second active (PENDING) payment for the same auction must fail at PostgreSQL level
            Payment duplicate = new Payment();
            duplicate.setAuctionId(testAuctionId);
            duplicate.setWinnerId(55L);
            duplicate.setAmount(new BigDecimal("15000.00"));
            duplicate.setPaymentDate(LocalDateTime.now());
            duplicate.setPaymentStatus("PENDING");
            duplicate.setTransactionReference("TXN-TEST-" + UUID.randomUUID().toString().substring(0, 8));

            assertThrows(DataIntegrityViolationException.class, () -> paymentRepository.saveAndFlush(duplicate));

            // Mark first payment as FAILED -> legitimate recovery payment must now succeed
            savedFirst.setPaymentStatus("FAILED");
            paymentRepository.saveAndFlush(savedFirst);

            Payment recovery = new Payment();
            recovery.setAuctionId(testAuctionId);
            recovery.setWinnerId(55L);
            recovery.setAmount(new BigDecimal("15000.00"));
            recovery.setPaymentDate(LocalDateTime.now());
            recovery.setPaymentStatus("PENDING");
            recovery.setTransactionReference("TXN-TEST-" + UUID.randomUUID().toString().substring(0, 8));
            Payment savedRecovery = paymentRepository.saveAndFlush(recovery);
            createdIds.add(savedRecovery.getId());

            assertEquals("PENDING", savedRecovery.getPaymentStatus());
        } finally {
            paymentRepository.deleteAllById(createdIds);
        }
    }
}
