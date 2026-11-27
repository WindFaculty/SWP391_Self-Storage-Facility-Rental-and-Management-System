package com.storage.payment.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.util.Objects;

@Entity
@Table(name = "refund_deductions")
public class RefundDeduction {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "refund_request_id", nullable = false)
    private Long refundRequestId;

    @Column(name = "invoice_id")
    private Long invoiceId;

    @Column(name = "fee_type_id")
    private Long feeTypeId;

    @Column(name = "description", nullable = false, length = 255)
    private String description;

    @Column(name = "amount", nullable = false, precision = 14, scale = 2)
    private BigDecimal amount;

    protected RefundDeduction() {
    }

    public static RefundDeduction create(Long refundRequestId, Long invoiceId, Long feeTypeId,
                                         String description, BigDecimal amount) {
        Objects.requireNonNull(refundRequestId, "refundRequestId");
        if (description == null || description.isBlank()) {
            throw new IllegalArgumentException("description is required");
        }
        if (amount == null || amount.signum() < 0) {
            throw new IllegalArgumentException("amount must be >= 0");
        }
        RefundDeduction item = new RefundDeduction();
        item.refundRequestId = refundRequestId;
        item.invoiceId = invoiceId;
        item.feeTypeId = feeTypeId;
        item.description = description.trim();
        item.amount = amount;
        return item;
    }

    public Long getId() { return id; }
    public Long getRefundRequestId() { return refundRequestId; }
    public Long getInvoiceId() { return invoiceId; }
    public Long getFeeTypeId() { return feeTypeId; }
    public String getDescription() { return description; }
    public BigDecimal getAmount() { return amount; }
}
