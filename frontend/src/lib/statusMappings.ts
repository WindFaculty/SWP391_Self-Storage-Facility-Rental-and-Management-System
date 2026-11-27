import type { StatusTone } from '../components/ui/StatusLabel';
import type {
  InvoiceStatus,
  InvoiceType,
  PaymentAttemptStatus,
  RefundStatus,
  RefundType,
} from '../features/billing/types';
import type { RentalStatus } from '../features/rental/types';
import type { SupportTicketCategory, TicketStatus } from '../features/support/types';

export interface StatusDisplay {
  label: string;
  tone: StatusTone;
}

export const RENTAL_STATUS_DISPLAY: Record<RentalStatus, StatusDisplay> = {
  PENDING_PAYMENT: { label: 'Chờ thanh toán', tone: 'warning' },
  RESERVED: { label: 'Chờ nhận kho', tone: 'info' },
  ACTIVE: { label: 'Đang thuê', tone: 'success' },
  RETURN_REQUESTED: { label: 'Đã yêu cầu trả kho', tone: 'info' },
  OVERDUE: { label: 'Quá hạn', tone: 'danger' },
  RETURNED: { label: 'Đã trả kho', tone: 'neutral' },
  CANCELLED: { label: 'Đã hủy', tone: 'neutral' },
  EXPIRED: { label: 'Hết hạn giữ chỗ', tone: 'neutral' },
};

export const getRentalStatusDisplay = (status: RentalStatus | string): StatusDisplay =>
  RENTAL_STATUS_DISPLAY[status as RentalStatus] ?? { label: status, tone: 'neutral' };

export const INVOICE_STATUS_DISPLAY: Record<InvoiceStatus, StatusDisplay> = {
  PENDING: { label: 'Chờ thanh toán', tone: 'warning' },
  PAID: { label: 'Đã thanh toán', tone: 'success' },
  CANCELLED: { label: 'Đã hủy', tone: 'neutral' },
  EXPIRED: { label: 'Hết hạn', tone: 'danger' },
};

export const INVOICE_TYPE_LABELS: Record<InvoiceType, string> = {
  DEPOSIT: 'Tiền cọc',
  RENTAL: 'Tiền thuê',
  RENEWAL: 'Gia hạn',
  EXTRA: 'Phụ phí',
  OVERDUE: 'Phí quá hạn',
};

export const PAYMENT_ATTEMPT_STATUS_DISPLAY: Record<PaymentAttemptStatus, StatusDisplay> = {
  PENDING: { label: 'Đang chờ xác nhận', tone: 'info' },
  SUCCESS: { label: 'Đã xác nhận thanh toán', tone: 'success' },
  FAILED: { label: 'Thanh toán thất bại', tone: 'danger' },
  REFUNDED: { label: 'Đã hoàn tiền', tone: 'neutral' },
  RECONCILING: { label: 'Cần đối soát', tone: 'warning' },
};

export const TICKET_STATUS_DISPLAY: Record<TicketStatus, StatusDisplay> = {
  OPEN: { label: 'Mới tiếp nhận', tone: 'info' },
  IN_PROGRESS: { label: 'Đang xử lý', tone: 'warning' },
  RESOLVED: { label: 'Đã giải quyết', tone: 'success' },
  CLOSED: { label: 'Đã đóng', tone: 'neutral' },
};

export const TICKET_CATEGORY_LABELS: Record<SupportTicketCategory, string> = {
  UNIT: 'Kho lưu trữ',
  LOCK: 'Khóa',
  ACCESS: 'Ra vào',
  PAYMENT: 'Thanh toán',
  ITEMS: 'Hàng hóa',
  OTHER: 'Khác',
};

export const REFUND_TYPE_LABELS: Record<RefundType, string> = {
  EARLY_RETURN: 'Trả kho sớm (mất cọc)',
  NOTICE_WINDOW_RETURN: 'Trả trong hạn báo trước (hoàn cọc)',
  END_OF_TERM_RETURN: 'Hết hạn / Đúng hạn (hoàn cọc)',
  RESERVED_CANCELLATION: 'Hủy đặt chỗ',
  LATE_PAYMENT: 'Thanh toán trễ hạn',
  MANUAL_ADJUSTMENT: 'Điều chỉnh thủ công',
};

export const REFUND_STATUS_DISPLAY: Record<RefundStatus, StatusDisplay> = {
  AWAITING_BANK_INFO: { label: 'Chờ điền STK ngân hàng', tone: 'warning' },
  PENDING_TRANSFER: { label: 'Chờ quản lý kho chuyển tiền', tone: 'info' },
  COMPLETED: { label: 'Đã hoàn tiền', tone: 'success' },
  CANCELLED: { label: 'Đã hủy', tone: 'neutral' },
};
