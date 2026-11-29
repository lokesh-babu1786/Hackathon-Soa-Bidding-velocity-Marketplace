package com.bidvelocity.payment.service;

import com.bidvelocity.payment.client.AuctionClient;
import com.bidvelocity.payment.dto.AuctionResponse;
import com.bidvelocity.payment.dto.PaymentRequest;
import com.bidvelocity.payment.dto.PaymentResponse;
import com.bidvelocity.payment.entity.Payment;
import com.bidvelocity.payment.exception.DuplicatePaymentException;
import com.bidvelocity.payment.repository.PaymentRepository;
import feign.FeignException;
import feign.Request;
import feign.Response;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PaymentServiceTest {

    @Mock
    private PaymentRepository paymentRepository;

    @Mock
    private AuctionClient auctionClient;

    @InjectMocks
    private PaymentService paymentService;

    private PaymentRequest validRequest;
    private Payment samplePayment;
    private AuctionResponse closedAuction;

    @BeforeEach
    void setUp() {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(2L, null, List.of(new SimpleGrantedAuthority("ROLE_BIDDER")))
        );

        validRequest = new PaymentRequest();
        validRequest.setAuctionId(1L);
        validRequest.setWinnerId(2L);
        validRequest.setAmount(new BigDecimal("550000.00"));

        samplePayment = new Payment();
        samplePayment.setId(100L);
        samplePayment.setAuctionId(1L);
        samplePayment.setWinnerId(2L);
        samplePayment.setAmount(new BigDecimal("550000.00"));
        samplePayment.setPaymentDate(LocalDateTime.now());
        samplePayment.setPaymentStatus("PENDING");
        samplePayment.setTransactionReference("TXN-1-A1B2C3D4");

        closedAuction = new AuctionResponse();
        closedAuction.setId(1L);
        closedAuction.setItemName("Rare Diamond Watch");
        closedAuction.setStatus("CLOSED");
        closedAuction.setHighestBidder(2L);
        closedAuction.setCurrentHighestBid(new BigDecimal("550000.00"));
        closedAuction.setSellerId(10L);
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("Valid winner payment creation succeeds and creates PENDING payment")
    void createPayment_Success() {
        when(paymentRepository.findByAuctionId(1L)).thenReturn(Collections.emptyList());
        when(auctionClient.getAuctionById(1L)).thenReturn(closedAuction);
        when(paymentRepository.save(any(Payment.class))).thenAnswer(invocation -> {
            Payment p = invocation.getArgument(0);
            p.setId(100L);
            return p;
        });

        PaymentResponse created = paymentService.createPayment(validRequest);

        assertNotNull(created);
        assertEquals(1L, created.getAuctionId());
        assertEquals(2L, created.getWinnerId());
        assertEquals(new BigDecimal("550000.00"), created.getAmount());
        assertEquals("PENDING", created.getPaymentStatus());
        assertTrue(created.getTransactionReference().startsWith("TXN-1-"));
        verify(paymentRepository, times(1)).save(any(Payment.class));
    }

    @Test
    @DisplayName("Duplicate active payment for same auction is rejected")
    void createPayment_DuplicateRejected() {
        when(paymentRepository.findByAuctionId(1L)).thenReturn(List.of(samplePayment));

        DuplicatePaymentException exception = assertThrows(DuplicatePaymentException.class, () ->
                paymentService.createPayment(validRequest)
        );

        assertTrue(exception.getMessage().contains("already exists"));
        verify(paymentRepository, never()).save(any(Payment.class));
    }

    @Test
    @DisplayName("Payment creation fails when auction is not CLOSED")
    void createPayment_AuctionNotClosed_Throws() {
        closedAuction.setStatus("ACTIVE");
        when(paymentRepository.findByAuctionId(1L)).thenReturn(Collections.emptyList());
        when(auctionClient.getAuctionById(1L)).thenReturn(closedAuction);

        IllegalStateException exception = assertThrows(IllegalStateException.class, () ->
                paymentService.createPayment(validRequest)
        );

        assertTrue(exception.getMessage().contains("not CLOSED"));
        verify(paymentRepository, never()).save(any(Payment.class));
    }

    @Test
    @DisplayName("Payment creation fails closed when AuctionClient verification fails")
    void createPayment_AuctionVerificationFailure_FailsClosed() {
        when(paymentRepository.findByAuctionId(1L)).thenReturn(Collections.emptyList());
        Request req = Request.create(Request.HttpMethod.GET, "/auctions/1", Collections.emptyMap(), null, StandardCharsets.UTF_8, null);
        when(auctionClient.getAuctionById(1L)).thenThrow(FeignException.errorStatus(
                "getAuctionById",
                Response.builder().status(503).reason("Service Unavailable").request(req).headers(Collections.emptyMap()).build()
        ));

        assertThrows(FeignException.class, () -> paymentService.createPayment(validRequest));
        verify(paymentRepository, never()).save(any(Payment.class));
    }

    @Test
    @DisplayName("Payment creation fails closed when AuctionClient throws runtime exception")
    void createPayment_AuctionClientRuntimeFailure_FailsClosed() {
        when(paymentRepository.findByAuctionId(1L)).thenReturn(Collections.emptyList());
        when(auctionClient.getAuctionById(1L)).thenThrow(new RuntimeException("Connection refused"));

        IllegalStateException exception = assertThrows(IllegalStateException.class, () ->
                paymentService.createPayment(validRequest)
        );
        assertTrue(exception.getMessage().contains("verification failed"));
        verify(paymentRepository, never()).save(any(Payment.class));
    }

    @Test
    @DisplayName("Payment creation rejects unauthorized caller impersonating winner")
    void createPayment_UnauthorizedCaller_Throws() {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(99L, null, List.of(new SimpleGrantedAuthority("ROLE_BIDDER")))
        );
        when(paymentRepository.findByAuctionId(1L)).thenReturn(Collections.emptyList());
        when(auctionClient.getAuctionById(1L)).thenReturn(closedAuction);

        assertThrows(SecurityException.class, () -> paymentService.createPayment(validRequest));
        verify(paymentRepository, never()).save(any(Payment.class));
    }

    @Test
    @DisplayName("Payment creation rejects winner mismatch")
    void createPayment_WinnerMismatch_Throws() {
        closedAuction.setHighestBidder(99L);
        when(paymentRepository.findByAuctionId(1L)).thenReturn(Collections.emptyList());
        when(auctionClient.getAuctionById(1L)).thenReturn(closedAuction);

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class, () ->
                paymentService.createPayment(validRequest)
        );

        assertTrue(exception.getMessage().contains("does not match auction highest bidder"));
        verify(paymentRepository, never()).save(any(Payment.class));
    }

    @Test
    @DisplayName("Payment creation rejects incorrect amount")
    void createPayment_AmountMismatch_Throws() {
        closedAuction.setCurrentHighestBid(new BigDecimal("600000.00"));
        when(paymentRepository.findByAuctionId(1L)).thenReturn(Collections.emptyList());
        when(auctionClient.getAuctionById(1L)).thenReturn(closedAuction);

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class, () ->
                paymentService.createPayment(validRequest)
        );

        assertTrue(exception.getMessage().contains("does not match"));
        verify(paymentRepository, never()).save(any(Payment.class));
    }

    @Test
    @DisplayName("Existing PENDING payment checkout transitions to SUCCESS")
    void processPayment_ByWinner_Success() {
        when(paymentRepository.findById(100L)).thenReturn(Optional.of(samplePayment));
        when(paymentRepository.save(any(Payment.class))).thenAnswer(invocation -> invocation.getArgument(0));

        PaymentResponse processed = paymentService.processPayment(100L);

        assertNotNull(processed);
        assertEquals("SUCCESS", processed.getPaymentStatus());
        verify(paymentRepository, times(1)).save(samplePayment);
    }

    @Test
    @DisplayName("Existing PENDING payment checkout can transition to FAILED")
    void processPayment_FailureOutcome() {
        when(paymentRepository.findById(100L)).thenReturn(Optional.of(samplePayment));
        when(paymentRepository.save(any(Payment.class))).thenAnswer(invocation -> invocation.getArgument(0));

        PaymentResponse processed = paymentService.processPayment(100L, "FAILED");

        assertNotNull(processed);
        assertEquals("FAILED", processed.getPaymentStatus());
        verify(paymentRepository, times(1)).save(samplePayment);
    }

    @Test
    @DisplayName("Duplicate processing on already settled payment is rejected")
    void processPayment_AlreadySettledRejected() {
        samplePayment.setPaymentStatus("SUCCESS");
        when(paymentRepository.findById(100L)).thenReturn(Optional.of(samplePayment));

        assertThrows(DuplicatePaymentException.class, () -> paymentService.processPayment(100L));
        verify(paymentRepository, never()).save(any(Payment.class));
    }

    @Test
    @DisplayName("Admin can process payment")
    void processPayment_ByAdmin_Success() {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(999L, null, List.of(new SimpleGrantedAuthority("ROLE_ADMIN")))
        );

        when(paymentRepository.findById(100L)).thenReturn(Optional.of(samplePayment));
        when(paymentRepository.save(any(Payment.class))).thenAnswer(invocation -> invocation.getArgument(0));

        PaymentResponse processed = paymentService.processPayment(100L);

        assertNotNull(processed);
        assertEquals("SUCCESS", processed.getPaymentStatus());
        verify(paymentRepository, times(1)).save(samplePayment);
    }

    @Test
    @DisplayName("Unauthorized user cannot process another winner's payment")
    void processPayment_UnauthorizedUser_Throws() {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(3L, null, List.of(new SimpleGrantedAuthority("ROLE_BIDDER")))
        );

        when(paymentRepository.findById(100L)).thenReturn(Optional.of(samplePayment));

        SecurityException exception = assertThrows(SecurityException.class, () ->
                paymentService.processPayment(100L)
        );

        assertTrue(exception.getMessage().contains("Forbidden"));
        verify(paymentRepository, never()).save(samplePayment);
    }

    @Test
    void invalidWinnerRejected() {
        PaymentRequest invalidRequest = new PaymentRequest();
        invalidRequest.setAuctionId(1L);
        invalidRequest.setWinnerId(null);
        invalidRequest.setAmount(new BigDecimal("550000.00"));

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class, () ->
                paymentService.createPayment(invalidRequest)
        );

        assertTrue(exception.getMessage().contains("Invalid winner ID"));
        verify(paymentRepository, never()).save(any(Payment.class));
    }

    @Test
    void invalidAmountRejected() {
        PaymentRequest invalidRequest = new PaymentRequest();
        invalidRequest.setAuctionId(1L);
        invalidRequest.setWinnerId(2L);
        invalidRequest.setAmount(BigDecimal.ZERO);

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class, () ->
                paymentService.createPayment(invalidRequest)
        );

        assertTrue(exception.getMessage().contains("Invalid amount"));
        verify(paymentRepository, never()).save(any(Payment.class));
    }

    @Test
    @DisplayName("Winner and ADMIN can retrieve payments; another bidder receives SecurityException (403)")
    void paymentRetrievalOwnershipEnforced() {
        when(paymentRepository.findById(100L)).thenReturn(Optional.of(samplePayment));
        when(paymentRepository.findByWinnerId(2L)).thenReturn(List.of(samplePayment));
        when(paymentRepository.findByAuctionId(1L)).thenReturn(List.of(samplePayment));

        // Winner (2L) can read own payments
        assertEquals(100L, paymentService.getPayment(100L).getId());
        assertEquals(1, paymentService.getPaymentsByWinner(2L).size());
        assertEquals(1, paymentService.getPaymentsByAuction(1L).size());

        // Another bidder (3L) is blocked on all three retrieval methods
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(3L, null, List.of(new SimpleGrantedAuthority("ROLE_BIDDER")))
        );
        assertThrows(SecurityException.class, () -> paymentService.getPayment(100L));
        assertThrows(SecurityException.class, () -> paymentService.getPaymentsByWinner(2L));
        assertThrows(SecurityException.class, () -> paymentService.getPaymentsByAuction(1L));

        // ADMIN can read any payment
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(999L, null, List.of(new SimpleGrantedAuthority("ROLE_ADMIN")))
        );
        assertEquals(100L, paymentService.getPayment(100L).getId());
        assertEquals(1, paymentService.getPaymentsByWinner(2L).size());
        assertEquals(1, paymentService.getPaymentsByAuction(1L).size());
    }

    @Test
    @DisplayName("Phase 16 unit alias: createPayment()")
    void createPayment() {
        createPayment_Success();
    }

    @Test
    @DisplayName("Phase 16 unit alias: processPayment()")
    void processPayment() {
        processPayment_ByWinner_Success();
    }

    @Test
    @DisplayName("Phase 16 unit alias: paymentSuccess()")
    void paymentSuccess() {
        when(paymentRepository.findById(100L)).thenReturn(Optional.of(samplePayment));
        when(paymentRepository.save(any(Payment.class))).thenAnswer(invocation -> invocation.getArgument(0));

        PaymentResponse processed = paymentService.processPayment(100L, "SUCCESS");

        assertNotNull(processed);
        assertEquals("SUCCESS", processed.getPaymentStatus());
    }

    @Test
    @DisplayName("Only ADMIN can retrieve all marketplace payments")
    void getAllPaymentsForAdminEnforced() {
        when(paymentRepository.findAll()).thenReturn(List.of(samplePayment));

        // BIDDER rejected
        assertThrows(SecurityException.class, () -> paymentService.getAllPaymentsForAdmin());

        // ADMIN allowed
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(999L, null, List.of(new SimpleGrantedAuthority("ROLE_ADMIN")))
        );
        assertEquals(1, paymentService.getAllPaymentsForAdmin().size());
    }

    @Test
    @DisplayName("Database unique constraint violation translates to DuplicatePaymentException (409)")
    void createPayment_DataIntegrityViolationTranslatedTo409() {
        when(paymentRepository.findByAuctionId(1L)).thenReturn(Collections.emptyList());
        when(auctionClient.getAuctionById(1L)).thenReturn(closedAuction);
        when(paymentRepository.save(any(Payment.class)))
                .thenThrow(new DataIntegrityViolationException("uk_payments_active_auction violation"));

        assertThrows(DuplicatePaymentException.class, () -> paymentService.createPayment(validRequest));
    }

    @Test
    @DisplayName("Legitimate retry payment creation succeeds when prior attempt is FAILED")
    void createPayment_AllowsRecoveryAfterFailedAttempt() {
        Payment failed = new Payment();
        failed.setId(99L);
        failed.setAuctionId(1L);
        failed.setWinnerId(2L);
        failed.setAmount(new BigDecimal("550000.00"));
        failed.setPaymentStatus("FAILED");

        when(paymentRepository.findByAuctionId(1L)).thenReturn(List.of(failed));
        when(auctionClient.getAuctionById(1L)).thenReturn(closedAuction);
        when(paymentRepository.save(any(Payment.class))).thenAnswer(inv -> {
            Payment p = inv.getArgument(0);
            p.setId(101L);
            return p;
        });

        PaymentResponse retry = paymentService.createPayment(validRequest);
        assertEquals("PENDING", retry.getPaymentStatus());
        assertEquals(101L, retry.getId());
    }
}
