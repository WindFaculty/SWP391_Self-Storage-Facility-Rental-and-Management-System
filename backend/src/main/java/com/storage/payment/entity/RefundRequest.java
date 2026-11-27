package com.storage.payment.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/**
 * Tracks customer refund payouts across early returns, notice-window/end-of-term
 * deposit returns, reserved cancellations, and late gateway payments.
 */
@Entity
@Table(name = "refund_requests")
public class RefundRequest {

    public enum RefundType {
        EARLY_RETURN,
        NOTICE_WINDOW_RETURN,
        END_OF_TERM_RETURN,
        RESERVED_CANCELLATION,
        LATE_PAYMENT,
        MANUAL_ADJUSTMENT
    }

    public enum Status {
        AWAITING_BANK_INFO,
        PENDING_TRANSFER,
        COMPLETED,
        CANCELLED
    }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "facility_id", nullable = false)
    private Long facilityId;

    @Column(name = "rental_id", nullable = false)
    private Long rentalId;

    @Column(name = "payment_attempt_id")
    private Long paymentAttemptId;

    @Enumerated(EnumType.STRING)
    @Column(name = "refund_type", nullable = false, length = 30)
    private RefundType refundType;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 24)
    private Status status;

    @Column(name = "total_rent_amount", nullable = false, precision = 14, scale = 2)
    private BigDecimal totalRentAmount = BigDecimal.ZERO;

    @Column(name = "deposit_amount", nullable = false, precision = 14, scale = 2)
    private BigDecimal depositAmount = BigDecimal.ZERO;

    @Column(name = "total_days")
    private Integer totalDays;

    @Column(name = "used_days")
    private Integer usedDays;

    @Column(name = "used_rent_amount", nullable = false, precision = 14, scale = 2)
    private BigDecimal usedRentAmount = BigDecimal.ZERO;

    @Column(name = "forfeited_deposit_amount", nullable = false, precision = 14, scale = 2)
    private BigDecimal forfeitedDepositAmount = BigDecimal.ZERO;

    @Column(name = "gross_refund_amount", nullable = false, precision = 14, scale = 2)
    private BigDecimal grossRefundAmount;

    @Column(name = "deduction_amount", nullable = false, precision = 14, scale = 2)
    private BigDecimal deductionAmount = BigDecimal.ZERO;

    @Column(name = "net_refund_amount", nullable = false, precision = 14, scale = 2)
    private BigDecimal netRefundAmount;

    @Column(name = "bank_name", length = 100)
    private String bankName;

    @Column(name = "bank_account_no", length = 50)
    private String bankAccountNo;

    @Column(name = "bank_account_holder", length = 120)
    private String bankAccountHolder;

    @Column(name = "proof_image_key", length = 120)
    private String proofImageKey;

    @Column(name = "proof_content_type", length = 60)
    private String proofContentType;

    @Column(name = "transfer_reference", length = 120)
    private String transferReference;

    @Column(name = "note", length = 500)
    private String note;

    @Column(name = "created_by_user_id")
    private Long createdByUserId;

    @Column(name = "completed_by_user_id")
    private Long completedByUserId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    protected RefundRequest() {
    }

    public static RefundRequest create(
            Long facilityId,
            Long rentalId,
            Long paymentAttemptId,
            RefundType refundType,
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
            String note,
            Long createdByUserId
    ) {
        Objects.requireNonNull(facilityId, "facilityId");
        Objects.requireNonNull(rentalId, "rentalId");
        Objects.requireNonNull(refundType, "refundType");
        if (netRefundAmount == null || netRefundAmount.signum() <= 0) {
            throw new IllegalArgumentException("netRefundAmount must be > 0");
        }

        RefundRequest refund = new RefundRequest();
        refund.facilityId = facilityId;
        refund.rentalId = rentalId;
        refund.paymentAttemptId = paymentAttemptId;
        refund.refundType = refundType;
        refund.totalRentAmount = nonNullZero(totalRentAmount);
        refund.depositAmount = nonNullZero(depositAmount);
        refund.totalDays = totalDays;
        refund.usedDays = usedDays;
        refund.usedRentAmount = nonNullZero(usedRentAmount);
        refund.forfeitedDepositAmount = nonNullZero(forfeitedDepositAmount);
        refund.grossRefundAmount = nonNullZero(grossRefundAmount);
        refund.deductionAmount = nonNullZero(deductionAmount);
        refund.netRefundAmount = netRefundAmount;
        refund.bankName = trimToNull(bankName);
        refund.bankAccountNo = trimToNull(bankAccountNo);
        refund.bankAccountHolder = trimToNull(bankAccountHolder);
        refund.status = hasCompleteBankInfo(refund.bankName, refund.bankAccountNo, refund.bankAccountHolder)
                ? Status.PENDING_TRANSFER
                : Status.AWAITING_BANK_INFO;
        refund.note = trimToNull(note);
        refund.createdByUserId = createdByUserId;
        refund.createdAt = Instant.now();
        return refund;
    }

    public void updatePayoutAccount(String bankName, String bankAccountNo, String bankAccountHolder) {
        if (status == Status.COMPLETED || status == Status.CANCELLED) {
            throw new IllegalStateException("Cannot update bank details in status " + status);
        }
        String name = trimToNull(bankName);
        String number = trimToNull(bankAccountNo);
        String holder = trimToNull(bankAccountHolder);
        if (!hasCompleteBankInfo(name, number, holder)) {
            throw new IllegalArgumentException("Bank name, account number, and account holder are required");
        }
        this.bankName = name;
        this.bankAccountNo = number;
        this.bankAccountHolder = holder;
        if (this.status == Status.AWAITING_BANK_INFO) {
            this.status = Status.PENDING_TRANSFER;
        }
    }

    public void complete(Long completedByUserId, String proofImageKey, String proofContentType,
                         String transferReference, String note) {
        if (status != Status.PENDING_TRANSFER) {
            throw new IllegalStateException("Refund request must be PENDING_TRANSFER to complete: " + status);
        }
        if (proofImageKey == null || proofImageKey.isBlank()) {
            throw new IllegalArgumentException("proofImageKey is required");
        }
        this.proofImageKey = proofImageKey;
        this.proofContentType = proofContentType;
        this.transferReference = trimToNull(transferReference);
        if (note != null && !note.isBlank()) {
            this.note = note.trim();
        }
        this.completedByUserId = Objects.requireNonNull(completedByUserId, "completedByUserId");
        this.completedAt = Instant.now();
        this.status = Status.COMPLETED;
    }

    public void cancel(String note) {
        if (status == Status.COMPLETED || status == Status.CANCELLED) {
            throw new IllegalStateException("Cannot cancel refund in status " + status);
        }
        if (note != null && !note.isBlank()) {
            this.note = note.trim();
        }
        this.status = Status.CANCELLED;
    }

    private static boolean hasCompleteBankInfo(String bankName, String accountNo, String accountHolder) {
        return bankName != null && !bankName.isBlank()
                && accountNo != null && !accountNo.isBlank()
                && accountHolder != null && !accountHolder.isBlank();
    }

    private static BigDecimal nonNullZero(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    public Long getId() { return id; }
    public Long getFacilityId() { return facilityId; }
    public Long getRentalId() { return rentalId; }
    public Long getPaymentAttemptId() { return paymentAttemptId; }
    public RefundType getRefundType() { return refundType; }
    public Status getStatus() { return status; }
    public BigDecimal getTotalRentAmount() { return totalRentAmount; }
    public BigDecimal getDepositAmount() { return depositAmount; }
    public Integer getTotalDays() { return totalDays; }
    public Integer getUsedDays() { return usedDays; }
    public BigDecimal getUsedRentAmount() { return usedRentAmount; }
    public BigDecimal getForfeitedDepositAmount() { return forfeitedDepositAmount; }
    public BigDecimal getGrossRefundAmount() { return grossRefundAmount; }
    public BigDecimal getDeductionAmount() { return deductionAmount; }
    public BigDecimal getNetRefundAmount() { return netRefundAmount; }
    public String getBankName() { return bankName; }
    public String getBankAccountNo() { return bankAccountNo; }
    public String getBankAccountHolder() { return bankAccountHolder; }
    public String getProofImageKey() { return proofImageKey; }
    public String getProofContentType() { return proofContentType; }
    public String getTransferReference() { return transferReference; }
    public String getNote() { return note; }
    public Long getCreatedByUserId() { return createdByUserId; }
    public Long getCompletedByUserId() { return completedByUserId; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getCompletedAt() { return completedAt; }
}
