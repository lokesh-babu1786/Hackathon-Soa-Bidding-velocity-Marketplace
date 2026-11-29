package com.bidvelocity.payment.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;

/**
 * Ensures PostgreSQL enforces at most one active (non-FAILED/CANCELLED) payment per auction.
 */
@Component
public class PaymentConstraintInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(PaymentConstraintInitializer.class);

    private final DataSource dataSource;
    private final JdbcTemplate jdbcTemplate;

    public PaymentConstraintInitializer(DataSource dataSource, JdbcTemplate jdbcTemplate) {
        this.dataSource = dataSource;
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public void run(ApplicationArguments args) {
        try (Connection connection = dataSource.getConnection()) {
            String product = connection.getMetaData().getDatabaseProductName();
            if (product != null && product.toLowerCase().contains("postgresql")) {
                jdbcTemplate.execute(
                        "CREATE UNIQUE INDEX IF NOT EXISTS uk_payments_active_auction " +
                        "ON payments (auction_id) " +
                        "WHERE UPPER(payment_status) NOT IN ('FAILED', 'CANCELLED')"
                );
                log.info("Verified PostgreSQL partial unique index uk_payments_active_auction on payments(auction_id)");
            }
        } catch (Exception ex) {
            log.warn("Could not verify partial unique index uk_payments_active_auction: {}", ex.getMessage());
        }
    }
}
