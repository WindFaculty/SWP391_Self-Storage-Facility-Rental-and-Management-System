export type InvoiceStatus = 'PENDING' | 'PAID' | 'CANCELLED' | 'EXPIRED';

export type InvoiceType = 'DEPOSIT' | 'RENTAL' | 'RENEWAL' | 'EXTRA' | 'OVERDUE';

export interface InvoiceSummary {
  id: string;
  type?: InvoiceType;
  status: InvoiceStatus;
  rentAmount?: number | null;
  depositAmount?: number | null;
  totalAmount: number;
  dueAt?: string | null;
}

export interface Invoice extends InvoiceSummary {
  rentalId: string;
  type: InvoiceType;
  issuedAt?: string | null;
}

export type PaymentAttemptStatus = 'PENDING' | 'SUCCESS' | 'FAILED' | 'REFUNDED' | 'RECONCILING';

export interface PaymentAttempt {
  reference: string;
  status: PaymentAttemptStatus;
  amount: number;
  invoiceId: string;
  rentalId?: string | null;
}

export type RefundType =
  | 'EARLY_RETURN'
  | 'NOTICE_WINDOW_RETURN'
  | 'END_OF_TERM_RETURN'
  | 'RESERVED_CANCELLATION'
  | 'LATE_PAYMENT'
  | 'MANUAL_ADJUSTMENT';

export type RefundStatus =
  | 'AWAITING_BANK_INFO'
  | 'PENDING_TRANSFER'
  | 'COMPLETED'
  | 'CANCELLED';

export interface UnpaidInvoiceSummary {
  id: number;
  type: InvoiceType | string;
  description?: string | null;
  totalAmount: number;
}

export interface ReturnPreview {
  rentalId: number;
  refundType: RefundType;
  returnNoticeDays: number;
  daysRemaining: number;
  startDate: string;
  endDate: string;
  effectiveReturnDate: string;
  totalDays: number;
  usedDays: number;
  totalRentAmount: number;
  rentPaidAmount: number;
  depositPaidAmount: number;
  usedRentAmount: number;
  forfeitedDepositAmount: number;
  estimatedGrossRefund: number;
  unpaidFeesAmount: number;
  estimatedNetRefund: number;
  bankInfoRequired: boolean;
  unpaidInvoices: UnpaidInvoiceSummary[];
}

export interface RefundDeduction {
  id: number;
  invoiceId?: number | null;
  feeTypeId?: number | null;
  description: string;
  amount: number;
}

export interface RefundRequest {
  id: number;
  facilityId: number;
  facilityName?: string | null;
  rentalId: number;
  unitCode?: string | null;
  customerName?: string | null;
  customerPhone?: string | null;
  refundType: RefundType;
  status: RefundStatus;
  totalRentAmount: number;
  depositAmount: number;
  totalDays?: number | null;
  usedDays?: number | null;
  usedRentAmount: number;
  forfeitedDepositAmount: number;
  grossRefundAmount: number;
  deductionAmount: number;
  netRefundAmount: number;
  bankName?: string | null;
  bankAccountNo?: string | null;
  bankAccountHolder?: string | null;
  transferReference?: string | null;
  proofImageUrl?: string | null;
  note?: string | null;
  completedByName?: string | null;
  createdAt: string;
  completedAt?: string | null;
  deductions: RefundDeduction[];
}

export interface UpdatePayoutAccountPayload {
  bankName: string;
  bankAccountNo: string;
  bankAccountHolder: string;
}

export interface FeeTypeOption {
  id: number;
  code: string;
  name: string;
  defaultAmount: number;
}

export interface SettlementPreview {
  calculation: ReturnPreview;
  rentalStatus: string;
  unitCode: string;
  unitStatus: string;
  customerName?: string | null;
  customerPhone?: string | null;
  bankName?: string | null;
  bankAccountNo?: string | null;
  bankAccountHolder?: string | null;
  alreadySettled: boolean;
  feeTypes: FeeTypeOption[];
}

export interface SettlementFeeItem {
  feeTypeId?: number | null;
  description: string;
  amount: number;
}

export interface CompleteSettlementPayload {
  returnDate?: string;
  returnCondition: string;
  unitInspectionResult?: 'PASS' | 'FAIL' | '';
  feeItems: SettlementFeeItem[];
}

export interface SettlementResponse {
  rentalId: number;
  rentalStatus: string;
  unitStatus: string;
  grossRefundAmount: number;
  totalDeductionAmount: number;
  netRefundAmount: number;
  remainingOwedAmount: number;
  refund?: RefundRequest | null;
}

export interface OpsRefundList {
  items: RefundRequest[];
  awaitingBankInfoCount: number;
  pendingTransferCount: number;
  completedCount: number;
}
