package com.bidvelocity.payment.service;

import com.bidvelocity.payment.client.AuctionClient;
import com.bidvelocity.payment.dto.AuctionResponse;
import com.bidvelocity.payment.dto.PaymentRequest;
import com.bidvelocity.payment.dto.PaymentResponse;
import com.bidvelocity.payment.entity.Payment;
import com.bidvelocity.payment.exception.DuplicatePaymentException;
import com.bidvelocity.payment.repository.PaymentRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.math.BigDecimal;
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
        closedAuction.setTitle("Rare Diamond Watch");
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
    void createPayment_DuplicateRejected() {
        when(paymentRepository.findByAuctionId(1L)).thenReturn(List.of(samplePayment));

        DuplicatePaymentException exception = assertThrows(DuplicatePaymentException.class, () ->
                paymentService.createPayment(validRequest)
        );

        assertTrue(exception.getMessage().contains("already exists"));
        verify(paymentRepository, never()).save(any(Payment.class));
    }

    @Test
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
    void processPayment_ByWinner_Success() {
        // Authenticated as winner (userId: 2L)
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(2L, null, List.of(new SimpleGrantedAuthority("ROLE_BIDDER")))
        );

        when(paymentRepository.findById(100L)).thenReturn(Optional.of(samplePayment));
        when(paymentRepository.save(any(Payment.class))).thenAnswer(invocation -> invocation.getArgument(0));

        PaymentResponse processed = paymentService.processPayment(100L);

        assertNotNull(processed);
        assertEquals("SUCCESS", processed.getPaymentStatus());
        verify(paymentRepository, times(1)).save(samplePayment);
    }

    @Test
    void processPayment_ByAdmin_Success() {
        // Authenticated as Admin (userId: 999L)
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
    void processPayment_UnauthorizedUser_Throws() {
        // Authenticated as third party user (userId: 3L)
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
    void getPaymentsByWinner() {
        when(paymentRepository.findByWinnerId(2L)).thenReturn(List.of(samplePayment));

        List<PaymentResponse> results = paymentService.getPaymentsByWinner(2L);

        assertEquals(1, results.size());
        assertEquals(100L, results.get(0).getId());
    }

    @Test
    void getPaymentsByAuction() {
        when(paymentRepository.findByAuctionId(1L)).thenReturn(List.of(samplePayment));

        List<PaymentResponse> results = paymentService.getPaymentsByAuction(1L);

        assertEquals(1, results.size());
        assertEquals(1L, results.get(0).getAuctionId());
    }
}
