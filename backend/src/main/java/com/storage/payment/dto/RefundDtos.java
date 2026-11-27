package com.storage.payment.dto;

import com.storage.payment.entity.RefundRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public final class RefundDtos {

    private RefundDtos() {
    }

    public record UnpaidInvoiceSummary(
            Long id,
            String type,
            String description,
            BigDecimal totalAmount
    ) {
    }

    public record ReturnPreviewResponse(
            Long rentalId,
            RefundRequest.RefundType refundType,
            int returnNoticeDays,
            long daysRemaining,
            LocalDate startDate,
            LocalDate endDate,
            LocalDate effectiveReturnDate,
            long totalDays,
            long usedDays,
            BigDecimal totalRentAmount,
            BigDecimal rentPaidAmount,
            BigDecimal depositPaidAmount,
            BigDecimal usedRentAmount,
            BigDecimal forfeitedDepositAmount,
            BigDecimal estimatedGrossRefund,
            BigDecimal unpaidFeesAmount,
            BigDecimal estimatedNetRefund,
            boolean bankInfoRequired,
            List<UnpaidInvoiceSummary> unpaidInvoices
    ) {
    }

    public record FeeTypeOption(
            Long id,
            String code,
            String name,
            BigDecimal defaultAmount
    ) {
    }

    public record SettlementPreviewResponse(
            ReturnPreviewResponse calculation,
            String rentalStatus,
            String unitCode,
            String unitStatus,
            String customerName,
            String customerPhone,
            String bankName,
            String bankAccountNo,
            String bankAccountHolder,
            boolean alreadySettled,
            List<FeeTypeOption> feeTypes
    ) {
    }

    public record SettlementFeeItem(
            Long feeTypeId,
            String description,
            @NotNull @DecimalMin("0.00") BigDecimal amount
    ) {
    }

    public record CompleteSettlementRequest(
            LocalDate returnDate,
            String returnCondition,
            String unitInspectionResult,
            @Valid List<SettlementFeeItem> feeItems
    ) {
    }

    public record UpdatePayoutAccountRequest(
            @NotBlank(message = "Tên ngân hàng không được để trống") String bankName,
            @NotBlank(message = "Số tài khoản ngân hàng không được để trống") String bankAccountNo,
            @NotBlank(message = "Tên chủ tài khoản không được để trống") String bankAccountHolder
    ) {
    }

    public record CompleteRefundInput(
            String transferReference,
            String note
    ) {
    }

    public record RefundDeductionDto(
            Long id,
            Long invoiceId,
            Long feeTypeId,
            String description,
            BigDecimal amount
    ) {
    }

    public record RefundResponse(
            Long id,
            Long facilityId,
            String facilityName,
            Long rentalId,
            String unitCode,
            String customerName,
            String customerPhone,
            RefundRequest.RefundType refundType,
            RefundRequest.Status status,
            BigDecimal totalRentAmount,
            BigDecimal depositAmount,
            Integer totalDays,
            Integer usedDays,
            BigDecimal usedRentAmount,
            BigDecimal forfeitedDepositAmount,
            BigDecimal grossRefundAmount,
            BigDecimal deductionAmount,
            BigDecimal netRefundAmount,
            String bankName,
            String bankAccountNo,
            String bankAccountHolder,
            String transferReference,
            String proofImageUrl,
            String note,
            String completedByName,
            Instant createdAt,
            Instant completedAt,
            List<RefundDeductionDto> deductions
    ) {
    }

    public record SettlementResponse(
            Long rentalId,
            String rentalStatus,
            String unitStatus,
            BigDecimal grossRefundAmount,
            BigDecimal totalDeductionAmount,
            BigDecimal netRefundAmount,
            BigDecimal remainingOwedAmount,
            RefundResponse refund
    ) {
    }

    public record OpsRefundList(
            List<RefundResponse> items,
            long awaitingBankInfoCount,
            long pendingTransferCount,
            long completedCount
    ) {
    }
}
