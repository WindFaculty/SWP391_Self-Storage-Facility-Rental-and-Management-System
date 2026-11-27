-- Refund workflow: snapshot deposit & payout bank info on rentals, plus
-- refund_requests & refund_deductions for early return, notice-window return,
-- end-of-term deposit refund, reserved cancellation, and late payment refunds.

ALTER TABLE rentals
    ADD COLUMN deposit_amount DECIMAL(14,2) NOT NULL DEFAULT 0.00 AFTER price_per_month,
    ADD COLUMN settled_at DATETIME(6) NULL AFTER return_condition,
    ADD COLUMN payout_bank_name VARCHAR(100) NULL AFTER settled_at,
    ADD COLUMN payout_bank_account_no VARCHAR(50) NULL AFTER payout_bank_name,
    ADD COLUMN payout_bank_account_holder VARCHAR(120) NULL AFTER payout_bank_account_no,
    ADD CONSTRAINT ck_rentals_deposit_amount CHECK (deposit_amount >= 0);

UPDATE rentals r
SET r.deposit_amount = COALESCE((
    SELECT i.amount
    FROM invoices i
    WHERE i.rental_id = r.id AND i.invoice_type = 'DEPOSIT'
    ORDER BY i.id DESC
    LIMIT 1
), 0.00)
WHERE r.deposit_amount = 0.00;

CREATE TABLE refund_requests (
    id                       BIGINT        NOT NULL AUTO_INCREMENT PRIMARY KEY,
    facility_id              BIGINT        NOT NULL,
    rental_id                BIGINT        NOT NULL,
    payment_attempt_id       BIGINT        NULL,
    refund_type              VARCHAR(30)   NOT NULL,
    status                   VARCHAR(24)   NOT NULL DEFAULT 'PENDING_TRANSFER',
    total_rent_amount        DECIMAL(14,2) NOT NULL DEFAULT 0.00,
    deposit_amount           DECIMAL(14,2) NOT NULL DEFAULT 0.00,
    total_days               INT           NULL,
    used_days                INT           NULL,
    used_rent_amount         DECIMAL(14,2) NOT NULL DEFAULT 0.00,
    forfeited_deposit_amount DECIMAL(14,2) NOT NULL DEFAULT 0.00,
    gross_refund_amount      DECIMAL(14,2) NOT NULL,
    deduction_amount         DECIMAL(14,2) NOT NULL DEFAULT 0.00,
    net_refund_amount        DECIMAL(14,2) NOT NULL,
    bank_name                VARCHAR(100)  NULL,
    bank_account_no          VARCHAR(50)   NULL,
    bank_account_holder      VARCHAR(120)  NULL,
    proof_image_key          VARCHAR(120)  NULL,
    proof_content_type       VARCHAR(60)   NULL,
    transfer_reference       VARCHAR(120)  NULL,
    note                     VARCHAR(500)  NULL,
    created_by_user_id       BIGINT        NULL,
    completed_by_user_id     BIGINT        NULL,
    created_at               DATETIME(6)   NOT NULL DEFAULT (UTC_TIMESTAMP(6)),
    completed_at             DATETIME(6)   NULL,
    CONSTRAINT ck_refund_requests_type CHECK (refund_type IN (
        'EARLY_RETURN','NOTICE_WINDOW_RETURN','END_OF_TERM_RETURN',
        'RESERVED_CANCELLATION','LATE_PAYMENT','MANUAL_ADJUSTMENT'
    )),
    CONSTRAINT ck_refund_requests_status CHECK (status IN (
        'AWAITING_BANK_INFO','PENDING_TRANSFER','COMPLETED','CANCELLED'
    )),
    CONSTRAINT ck_refund_requests_amounts CHECK (
        total_rent_amount >= 0 AND deposit_amount >= 0 AND used_rent_amount >= 0
        AND forfeited_deposit_amount >= 0 AND gross_refund_amount >= 0
        AND deduction_amount >= 0 AND net_refund_amount >= 0
    ),
    CONSTRAINT fk_refund_requests_facility FOREIGN KEY (facility_id) REFERENCES facilities (id) ON DELETE RESTRICT,
    CONSTRAINT fk_refund_requests_rental FOREIGN KEY (rental_id) REFERENCES rentals (id) ON DELETE RESTRICT,
    CONSTRAINT fk_refund_requests_attempt FOREIGN KEY (payment_attempt_id) REFERENCES payment_attempts (id) ON DELETE RESTRICT,
    CONSTRAINT fk_refund_requests_created_by FOREIGN KEY (created_by_user_id) REFERENCES users (id) ON DELETE SET NULL,
    CONSTRAINT fk_refund_requests_completed_by FOREIGN KEY (completed_by_user_id) REFERENCES users (id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE INDEX ix_refund_requests_facility_status ON refund_requests (facility_id, status, created_at);
CREATE INDEX ix_refund_requests_rental ON refund_requests (rental_id);
CREATE INDEX ix_refund_requests_attempt ON refund_requests (payment_attempt_id);

CREATE TABLE refund_deductions (
    id                BIGINT        NOT NULL AUTO_INCREMENT PRIMARY KEY,
    refund_request_id BIGINT        NOT NULL,
    invoice_id        BIGINT        NULL,
    fee_type_id       BIGINT        NULL,
    description       VARCHAR(255)  NOT NULL,
    amount            DECIMAL(14,2) NOT NULL,
    CONSTRAINT ck_refund_deductions_amount CHECK (amount >= 0),
    CONSTRAINT fk_refund_deductions_refund FOREIGN KEY (refund_request_id) REFERENCES refund_requests (id) ON DELETE CASCADE,
    CONSTRAINT fk_refund_deductions_invoice FOREIGN KEY (invoice_id) REFERENCES invoices (id) ON DELETE SET NULL,
    CONSTRAINT fk_refund_deductions_fee_type FOREIGN KEY (fee_type_id) REFERENCES fee_types (id) ON DELETE SET NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE INDEX ix_refund_deductions_refund ON refund_deductions (refund_request_id);

INSERT IGNORE INTO fee_types (code, name, default_amount, active)
VALUES ('DAMAGE_REPAIR', 'Phí sửa chữa hư hại kho', 0.00, 1);
