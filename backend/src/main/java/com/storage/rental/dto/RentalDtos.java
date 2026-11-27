package com.storage.rental.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

import com.storage.rental.entity.Rental;
import com.storage.rental.entity.RentalStatus;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

public final class RentalDtos {

    private RentalDtos() {
    }

    public enum PaymentOption {
        FULL,
        DEPOSIT
    }

    public record HoldRequest(
            @NotNull Long facilityId,
            @NotNull Long unitTypeId,
            @NotNull LocalDate startDate,
            @Min(1) int rentalMonths,
            String note,
            PaymentOption paymentOption) {
        public HoldRequest(Long facilityId, Long unitTypeId, LocalDate startDate, int rentalMonths, String note) {
            this(facilityId, unitTypeId, startDate, rentalMonths, note, PaymentOption.FULL);
        }
    }

    public record UpdatePaymentOptionRequest(@NotNull PaymentOption paymentOption) {
    }

    public record RenewalRequest(@Min(1) int additionalMonths) {
    }

    public record CancelRentalRequest(String reason, String bankName, String bankAccountNo,
                                      String bankAccountHolder) {
    }

    public record ReturnRequest(LocalDate requestedDate, String note, String bankName,
                                String bankAccountNo, String bankAccountHolder) {
        public ReturnRequest(LocalDate requestedDate, String note) {
            this(requestedDate, note, null, null, null);
        }
    }

    public record InvoiceSummary(Long id, String type, String status, BigDecimal rentAmount,
                                 BigDecimal depositAmount, BigDecimal totalAmount, Instant dueAt) {
        public InvoiceSummary(Long id, String status, BigDecimal rentAmount,
                              BigDecimal depositAmount, BigDecimal totalAmount, Instant dueAt) {
            this(id, null, status, rentAmount, depositAmount, totalAmount, dueAt);
        }
    }

    public record RentalResponse(Long id, RentalStatus status, Long facilityId, String facilityName,
                                 Long unitId, String unitCode, Long unitTypeId, String unitTypeName,
                                 LocalDate startDate, LocalDate endDate, BigDecimal monthlyPrice,
                                 Instant holdExpiresAt, Long invoiceId, Instant createdAt) {

        public static RentalResponse of(Rental rental, Long facilityId, String facilityName,
                                        String unitCode, Long unitTypeId, String unitTypeName,
                                        Long invoiceId) {
            return new RentalResponse(rental.getId(), rental.getStatus(), facilityId, facilityName,
                    rental.getUnitId(), unitCode, unitTypeId, unitTypeName, rental.getStartDate(),
                    rental.getEndDate(), rental.getPricePerMonth(), rental.getPaymentExpiresAt(),
                    invoiceId, rental.getCreatedAt());
        }
    }

    public record HoldResponse(RentalResponse rental, InvoiceSummary invoice,
                               InvoiceSummary remainingInvoice, PaymentOption paymentOption) {
        public HoldResponse(RentalResponse rental, InvoiceSummary invoice) {
            this(rental, invoice, null, PaymentOption.FULL);
        }
    }

    public record RenewalResponse(RentalResponse rental, InvoiceSummary invoice) {
    }

    public record ReturnResponse(RentalResponse rental) {
    }
}
