package com.storage.payment.service;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import static org.mockito.ArgumentMatchers.any;
import org.mockito.Mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import org.mockito.junit.jupiter.MockitoExtension;

import com.storage.payment.entity.Invoice;
import com.storage.payment.entity.PaymentAttempt;
import com.storage.payment.repository.InvoiceRepository;
import com.storage.payment.repository.PaymentAttemptRepository;
import com.storage.rental.entity.RenewalStatus;
import com.storage.rental.entity.Rental;
import com.storage.rental.entity.RentalRenewal;
import com.storage.rental.entity.RentalStatus;
import com.storage.rental.repository.RentalRenewalRepository;
import com.storage.rental.repository.RentalRepository;

@ExtendWith(MockitoExtension.class)
class PaymentServiceTest {

    @Mock
    private InvoiceRepository invoiceRepository;

    @Mock
    private PaymentAttemptRepository paymentAttemptRepository;

    @Mock
    private RentalRepository rentalRepository;

    @Mock
    private RentalRenewalRepository renewalRepository;

    @Mock
    private RefundService refundService;

    private PaymentService paymentService;

    @BeforeEach
    void setUp() {
        paymentService = new PaymentService(invoiceRepository, paymentAttemptRepository,
                rentalRepository, renewalRepository, refundService);
    }

    @Test
    void gatewaySuccessOnDepositTransitionsPendingPaymentRentalToReserved() {
        Rental rental = Rental.createHold(9L, 4L, LocalDate.now(), LocalDate.now().plusMonths(1),
                new BigDecimal("1000000.00"), Instant.now().plusSeconds(900));
        Invoice depositInvoice = Invoice.create(Invoice.Type.DEPOSIT, 1L, null, null,
                "Tiền cọc", new BigDecimal("150000.00"), BigDecimal.ZERO, null);
        PaymentAttempt attempt = PaymentAttempt.pending(
                11L, new BigDecimal("150000.00"), "VNPAY", "VNPAY-DEP");

        when(paymentAttemptRepository.findByProviderReference("VNPAY-DEP"))
                .thenReturn(Optional.of(attempt));
        when(invoiceRepository.findById(11L)).thenReturn(Optional.of(depositInvoice));
        when(rentalRepository.findById(1L)).thenReturn(Optional.of(rental));

        paymentService.handleGatewayResult("VNPAY-DEP", true, Instant.now(), "14226114");

        assertEquals(Invoice.Status.PAID, depositInvoice.getStatus());
        assertEquals(RentalStatus.RESERVED, rental.getStatus());
    }

    private static Invoice pendingRentInvoice() {
        return Invoice.create(Invoice.Type.RENTAL, 1L, null, null, "Rent 1 month",
                new BigDecimal("100.00"), new BigDecimal("10.00"), null);
    }

    @Test
    void startAttemptSnapshotsInvoiceTotal() {
        Invoice invoice = pendingRentInvoice();
        when(invoiceRepository.findById(1L)).thenReturn(Optional.of(invoice));
        when(paymentAttemptRepository.existsByProviderReference("VNPAY-1")).thenReturn(false);
        when(paymentAttemptRepository.save(any(PaymentAttempt.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        PaymentAttempt attempt = paymentService.startAttempt(
                1L, new BigDecimal("90.00"), "VNPAY", "VNPAY-1");

        assertEquals(PaymentAttempt.Status.PENDING, attempt.getStatus());
        assertEquals(new BigDecimal("90.00"), attempt.getAmount());
        assertEquals("VNPAY-1", attempt.getProviderReference());
        assertEquals(new BigDecimal("90.00"), invoice.totalAmount());
    }

    @Test
    void startAttemptRejectsAmountMismatch() {
        when(invoiceRepository.findById(1L)).thenReturn(Optional.of(pendingRentInvoice()));

        assertThrows(IllegalArgumentException.class,
                () -> paymentService.startAttempt(1L, new BigDecimal("89.99"), "VNPAY", "VNPAY-1"));

        verifyNoInteractions(paymentAttemptRepository);
    }

    @Test
    void startAttemptRejectsNonPendingInvoice() {
        Invoice invoice = pendingRentInvoice();
        invoice.markPaid();
        when(invoiceRepository.findById(1L)).thenReturn(Optional.of(invoice));

        assertThrows(IllegalStateException.class,
                () -> paymentService.startAttempt(1L, new BigDecimal("90.00"), "VNPAY", "VNPAY-1"));

        verifyNoInteractions(paymentAttemptRepository);
    }

    @Test
    void gatewaySuccessMarksInvoicePaidOnce() {
        Invoice invoice = pendingRentInvoice();
        PaymentAttempt attempt = PaymentAttempt.pending(
                1L, new BigDecimal("90.00"), "VNPAY", "VNPAY-1");
        when(paymentAttemptRepository.findByProviderReference("VNPAY-1"))
                .thenReturn(Optional.of(attempt));
        when(invoiceRepository.findById(1L)).thenReturn(Optional.of(invoice));
        Instant paidAt = Instant.parse("2026-10-10T10:00:00Z");

        paymentService.handleGatewayResult("VNPAY-1", true, paidAt, "14226112");

        assertEquals(PaymentAttempt.Status.SUCCESS, attempt.getStatus());
        assertEquals(paidAt, attempt.getPaidAt());
        assertEquals("14226112", attempt.getGatewayTransactionNo());
        assertEquals(Invoice.Status.PAID, invoice.getStatus());

        paymentService.handleGatewayResult("VNPAY-1", true, paidAt, "14226112");

        assertEquals(PaymentAttempt.Status.SUCCESS, attempt.getStatus());
        assertEquals(Invoice.Status.PAID, invoice.getStatus());
        verify(invoiceRepository, times(1)).findById(1L);
    }

    @Test
    void gatewaySuccessAfterInvoiceCancelledRecordsAttemptAndTriggersRefund() {
        Invoice invoice = pendingRentInvoice();
        invoice.markCancelled();
        PaymentAttempt attempt = PaymentAttempt.pending(
                1L, new BigDecimal("90.00"), "VNPAY", "VNPAY-2");
        when(paymentAttemptRepository.findByProviderReference("VNPAY-2"))
                .thenReturn(Optional.of(attempt));
        when(invoiceRepository.findById(1L)).thenReturn(Optional.of(invoice));

        paymentService.handleGatewayResult("VNPAY-2", true,
                Instant.parse("2026-10-10T10:00:00Z"), "14226112");

        assertEquals(PaymentAttempt.Status.SUCCESS, attempt.getStatus());
        assertEquals(Invoice.Status.CANCELLED, invoice.getStatus());
        verify(refundService).createLatePaymentRefundIfNeeded(attempt, invoice);
    }

    @Test
    void gatewayFailureMarksAttemptFailed() {
        PaymentAttempt attempt = PaymentAttempt.pending(
                1L, new BigDecimal("90.00"), "VNPAY", "VNPAY-1");
        when(paymentAttemptRepository.findByProviderReference("VNPAY-1"))
                .thenReturn(Optional.of(attempt));

        paymentService.handleGatewayResult("VNPAY-1", false, null, null);

        assertEquals(PaymentAttempt.Status.FAILED, attempt.getStatus());
        assertEquals(null, attempt.getPaidAt());
        verifyNoInteractions(invoiceRepository);
    }

    @Test
    void gatewaySuccessOnRenewalTransitionsOverdueRentalBackToActive() {
        LocalDate today = LocalDate.now(ZoneId.of("Asia/Ho_Chi_Minh"));
        Rental rental = Rental.createHold(9L, 4L, today.minusMonths(2), today.minusDays(5),
                new BigDecimal("1000000.00"), Instant.now().minusSeconds(60));
        rental.transitionTo(RentalStatus.RESERVED);
        rental.transitionTo(RentalStatus.ACTIVE);
        rental.transitionTo(RentalStatus.OVERDUE);

        LocalDate newEnd = today.plusMonths(1);
        RentalRenewal renewal = RentalRenewal.request(rental, newEnd, Instant.now());
        Invoice invoice = Invoice.create(Invoice.Type.RENEWAL, 1L, 77L, null,
                "Gia hạn 1 tháng", new BigDecimal("1000000.00"), BigDecimal.ZERO, null);
        PaymentAttempt attempt = PaymentAttempt.pending(
                10L, new BigDecimal("1000000.00"), "VNPAY", "VNPAY-RENEW");

        when(paymentAttemptRepository.findByProviderReference("VNPAY-RENEW"))
                .thenReturn(Optional.of(attempt));
        when(invoiceRepository.findById(10L)).thenReturn(Optional.of(invoice));
        when(renewalRepository.findById(77L)).thenReturn(Optional.of(renewal));
        when(rentalRepository.findById(1L)).thenReturn(Optional.of(rental));

        paymentService.handleGatewayResult("VNPAY-RENEW", true, Instant.now(), "14226113");

        assertEquals(RentalStatus.ACTIVE, rental.getStatus());
        assertEquals(newEnd, rental.getEndDate());
        assertEquals(RenewalStatus.APPLIED, renewal.getStatus());
    }
}
