import { useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { ApiError } from '../../../api/client';
import { RefundProofImage } from '../../../components/media/RefundProofImage';
import { Button } from '../../../components/ui/Button';
import { EmptyState } from '../../../components/ui/EmptyState';
import { ErrorState } from '../../../components/ui/ErrorState';
import { Modal } from '../../../components/ui/Modal';
import { SkeletonList } from '../../../components/ui/Skeleton';
import { StatusLabel } from '../../../components/ui/StatusLabel';
import { cn } from '../../../lib/cn';
import { formatCurrency, formatDate, formatDateTime } from '../../../lib/format';
import {
  INVOICE_STATUS_DISPLAY,
  INVOICE_TYPE_LABELS,
  REFUND_STATUS_DISPLAY,
  REFUND_TYPE_LABELS,
} from '../../../lib/statusMappings';
import { useMyRentals } from '../../rental/hooks/useRentals';
import type { Rental } from '../../rental/types';
import { BankAccountFields, type BankAccountDraft } from '../components/BankAccountFields';
import { useMyInvoices } from '../hooks/useInvoices';
import { useCreateVnPayUrl } from '../hooks/usePayment';
import { useMyRefunds, useUpdatePayoutAccount } from '../hooks/useRefunds';
import type { Invoice, RefundRequest } from '../types';

type BillingTab = 'pending' | 'paid' | 'history' | 'refunds';

const TABS: { id: BillingTab; label: string }[] = [
  { id: 'pending', label: 'Cần thanh toán' },
  { id: 'paid', label: 'Đã thanh toán' },
  { id: 'history', label: 'Lịch sử' },
  { id: 'refunds', label: 'Hoàn tiền' },
];

const matchesTab = (invoice: Invoice, tab: Exclude<BillingTab, 'refunds'>): boolean => {
  if (tab === 'pending') return invoice.status === 'PENDING';
  if (tab === 'paid') return invoice.status === 'PAID';
  return invoice.status === 'CANCELLED' || invoice.status === 'EXPIRED';
};

const EMPTY_MESSAGES: Record<Exclude<BillingTab, 'refunds'>, string> = {
  pending: 'Bạn không có hóa đơn nào cần thanh toán.',
  paid: 'Chưa có hóa đơn nào đã thanh toán.',
  history: 'Chưa có hóa đơn nào đã hủy hoặc hết hạn.',
};

const describeRental = (rentals: Rental[], rentalId: string): string => {
  const rental = rentals.find((item) => String(item.id) === String(rentalId));
  if (!rental) return `Đơn #${String(rentalId ?? '').slice(0, 8).toUpperCase()}`;
  const facility = rental.facilityName ?? 'Cơ sở';
  return `${facility} · ${formatDate(rental.startDate)} – ${formatDate(rental.endDate)}`;
};

export const BillingPage = () => {
  const navigate = useNavigate();
  const invoicesQuery = useMyInvoices();
  const rentalsQuery = useMyRentals();
  const refundsQuery = useMyRefunds();
  const createVnPayUrl = useCreateVnPayUrl();
  const updatePayoutAccount = useUpdatePayoutAccount();

  const [tab, setTab] = useState<BillingTab>('pending');
  const [payingInvoiceId, setPayingInvoiceId] = useState<string | null>(null);
  const [actionError, setActionError] = useState<string | null>(null);
  const [editingRefund, setEditingRefund] = useState<RefundRequest | null>(null);
  const [bankDraft, setBankDraft] = useState<BankAccountDraft>({
    bankName: '',
    bankAccountNo: '',
    bankAccountHolder: '',
  });
  const [bankError, setBankError] = useState<string | null>(null);

  const invoices = invoicesQuery.data ?? [];
  const rentals = rentalsQuery.data ?? [];
  const refunds = refundsQuery.data ?? [];
  const visibleInvoices =
    tab === 'refunds' ? [] : invoices.filter((invoice) => matchesTab(invoice, tab));
  const pendingTotal = invoices
    .filter((invoice) => invoice.status === 'PENDING')
    .reduce((sum, invoice) => sum + invoice.totalAmount, 0);
  const awaitingBankCount = refunds.filter((r) => r.status === 'AWAITING_BANK_INFO').length;

  const handlePay = (invoiceId: string) => {
    setActionError(null);
    setPayingInvoiceId(invoiceId);
    createVnPayUrl.mutate(invoiceId, {
      onSuccess: ({ paymentUrl }) => window.location.assign(paymentUrl),
      onError: (err) => {
        setActionError(
          err instanceof ApiError
            ? err.message
            : 'Không tạo được liên kết thanh toán VNPay. Vui lòng thử lại.',
        );
        setPayingInvoiceId(null);
      },
    });
  };

  const openBankModal = (refund: RefundRequest) => {
    setEditingRefund(refund);
    setBankDraft({
      bankName: refund.bankName ?? '',
      bankAccountNo: refund.bankAccountNo ?? '',
      bankAccountHolder: refund.bankAccountHolder ?? '',
    });
    setBankError(null);
  };

  const handleSaveBankAccount = () => {
    if (!editingRefund) return;
    if (
      !bankDraft.bankName.trim() ||
      !bankDraft.bankAccountNo.trim() ||
      !bankDraft.bankAccountHolder.trim()
    ) {
      setBankError('Vui lòng nhập đầy đủ tên ngân hàng, số tài khoản và tên chủ tài khoản.');
      return;
    }
    setBankError(null);
    updatePayoutAccount.mutate(
      {
        refundId: editingRefund.id,
        payload: {
          bankName: bankDraft.bankName.trim(),
          bankAccountNo: bankDraft.bankAccountNo.trim(),
          bankAccountHolder: bankDraft.bankAccountHolder.trim(),
        },
      },
      {
        onSuccess: () => setEditingRefund(null),
        onError: (err) => {
          setBankError(
            err instanceof ApiError ? err.message : 'Không cập nhật được tài khoản ngân hàng.',
          );
        },
      },
    );
  };

  return (
    <section className="page-container px-4 py-10 sm:px-6 lg:px-10">
      <h1 className="text-page-title text-text-main">Thanh toán</h1>
      <p className="mt-2 text-body text-text-muted">
        Theo dõi hóa đơn tiền cọc, tiền thuê, gia hạn, phụ phí và các khoản hoàn tiền.
      </p>

      {invoicesQuery.isSuccess && pendingTotal > 0 ? (
        <p className="mt-4 rounded-md border border-warning-bg bg-warning-bg/60 px-4 py-3 text-table text-warning">
          Tổng cần thanh toán:{' '}
          <strong className="text-body-medium">{formatCurrency(pendingTotal)}</strong>
        </p>
      ) : null}

      {refundsQuery.isSuccess && awaitingBankCount > 0 ? (
        <div className="mt-3 flex flex-wrap items-center justify-between gap-3 rounded-md border border-warning/30 bg-warning-bg/60 px-4 py-3 text-table text-warning">
          <span>
            Bạn có <strong>{awaitingBankCount}</strong> khoản hoàn tiền đang chờ bổ sung thông tin
            tài khoản ngân hàng.
          </span>
          {tab !== 'refunds' ? (
            <Button variant="outline" size="sm" onClick={() => setTab('refunds')}>
              Xem mục Hoàn tiền
            </Button>
          ) : null}
        </div>
      ) : null}

      <div className="mt-6 flex flex-wrap gap-1 border-b border-border-hairline">
        {TABS.map((item) => (
          <button
            key={item.id}
            type="button"
            onClick={() => setTab(item.id)}
            className={cn(
              'cursor-pointer border-b-2 px-4 py-2.5 text-body-medium transition-colors',
              tab === item.id
                ? 'border-primary text-primary'
                : 'border-transparent text-text-muted hover:text-text-main',
            )}
          >
            {item.label}
            {item.id === 'refunds' && refunds.length > 0 ? ` (${refunds.length})` : ''}
          </button>
        ))}
      </div>

      {actionError ? (
        <p role="alert" className="mt-4 rounded-md border border-danger/20 bg-danger-bg px-3 py-2 text-label text-danger">
          {actionError}
        </p>
      ) : null}

      <div className="mt-6">
        {tab === 'refunds' ? (
          refundsQuery.isPending ? (
            <SkeletonList count={2} className="h-36" />
          ) : refundsQuery.isError ? (
            <ErrorState
              title="Không tải được danh sách hoàn tiền"
              onRetry={() => refundsQuery.refetch()}
            />
          ) : refunds.length === 0 ? (
            <EmptyState
              title="Bạn chưa có khoản hoàn tiền nào."
              description="Các khoản hoàn tiền khi trả kho sớm, hết hạn nhận lại cọc hoặc thanh toán trễ sẽ hiển thị tại đây."
              action={<Button onClick={() => navigate('/my-rentals')}>Xem Kho của tôi</Button>}
            />
          ) : (
            <div className="flex flex-col gap-4">
              {refunds.map((refund) => {
                const statusDisplay = REFUND_STATUS_DISPLAY[refund.status];
                return (
                  <article
                    key={refund.id}
                    className="flex flex-col gap-3 rounded-lg border border-border-hairline bg-surface p-5"
                  >
                    <div className="flex flex-wrap items-start justify-between gap-3">
                      <div className="flex flex-col gap-1">
                        <h2 className="text-subsection text-text-main">
                          {REFUND_TYPE_LABELS[refund.refundType]}
                        </h2>
                        <p className="text-table text-text-muted">
                          Phiếu #{refund.id} · Hợp đồng #{refund.rentalId}
                          {refund.facilityName ? ` · ${refund.facilityName}` : ''}
                          {refund.unitCode ? ` (${refund.unitCode})` : ''}
                        </p>
                        <p className="text-badge text-text-muted">
                          Tạo lúc {formatDateTime(refund.createdAt)}
                          {refund.completedAt ? ` · Hoàn tất ${formatDateTime(refund.completedAt)}` : ''}
                        </p>
                      </div>
                      <div className="flex flex-col items-end gap-1">
                        <span className="text-body-medium tabular-nums text-text-main">
                          {formatCurrency(refund.netRefundAmount)}
                        </span>
                        <StatusLabel label={statusDisplay.label} tone={statusDisplay.tone} />
                      </div>
                    </div>

                    <dl className="grid grid-cols-1 gap-x-6 gap-y-1.5 rounded-md border border-border-hairline bg-surface-muted/40 p-3 text-table sm:grid-cols-2">
                      {refund.refundType === 'EARLY_RETURN' ? (
                        <>
                          <div className="flex justify-between gap-2">
                            <dt className="text-text-muted">Tiền thuê gốc:</dt>
                            <dd className="tabular-nums text-text-main">
                              {formatCurrency(refund.totalRentAmount)}
                            </dd>
                          </div>
                          <div className="flex justify-between gap-2">
                            <dt className="text-text-muted">
                              Sử dụng ({refund.usedDays ?? 0}/{refund.totalDays ?? 0} ngày):
                            </dt>
                            <dd className="tabular-nums text-text-main">
                              −{formatCurrency(refund.usedRentAmount)}
                            </dd>
                          </div>
                          <div className="flex justify-between gap-2">
                            <dt className="text-text-muted">Tiền cọc (mất khi trả sớm):</dt>
                            <dd className="tabular-nums text-danger">
                              −{formatCurrency(refund.forfeitedDepositAmount)}
                            </dd>
                          </div>
                        </>
                      ) : (
                        <div className="flex justify-between gap-2">
                          <dt className="text-text-muted">Số tiền gốc trước khấu trừ:</dt>
                          <dd className="tabular-nums text-text-main">
                            {formatCurrency(refund.grossRefundAmount)}
                          </dd>
                        </div>
                      )}
                      <div className="flex justify-between gap-2">
                        <dt className="text-text-muted">Phí hư hại / quá hạn / hủy:</dt>
                        <dd className="tabular-nums text-danger">
                          −{formatCurrency(refund.deductionAmount)}
                        </dd>
                      </div>
                    </dl>

                    {refund.deductions.length > 0 ? (
                      <div className="rounded-md border border-border-hairline px-3 py-2 text-badge">
                        <p className="font-medium text-text-main">Chi tiết khoản phí đã trừ:</p>
                        <ul className="mt-1 space-y-1 text-text-muted">
                          {refund.deductions.map((item) => (
                            <li key={item.id} className="flex justify-between gap-3">
                              <span>{item.description}</span>
                              <span className="tabular-nums text-text-main">
                                −{formatCurrency(item.amount)}
                              </span>
                            </li>
                          ))}
                        </ul>
                      </div>
                    ) : null}

                    <div className="flex flex-wrap items-center justify-between gap-3 border-t border-border-hairline pt-3 text-table">
                      <div>
                        {refund.bankAccountNo ? (
                          <p className="text-text-muted">
                            Tài khoản nhận:{' '}
                            <strong className="text-text-main">
                              {refund.bankName} · {refund.bankAccountNo} · {refund.bankAccountHolder}
                            </strong>
                          </p>
                        ) : (
                          <p className="text-warning">
                            Chưa có thông tin tài khoản ngân hàng để quản lý kho chuyển tiền.
                          </p>
                        )}
                        {refund.transferReference ? (
                          <p className="mt-1 text-badge text-text-muted">
                            Mã giao dịch: <strong>{refund.transferReference}</strong>
                            {refund.completedByName ? ` · Thực hiện bởi ${refund.completedByName}` : ''}
                          </p>
                        ) : null}
                      </div>

                      {refund.status === 'AWAITING_BANK_INFO' ||
                        refund.status === 'PENDING_TRANSFER' ? (
                        <Button
                          variant={refund.status === 'AWAITING_BANK_INFO' ? 'primary' : 'outline'}
                          size="sm"
                          onClick={() => openBankModal(refund)}
                        >
                          {refund.status === 'AWAITING_BANK_INFO'
                            ? 'Điền tài khoản ngân hàng'
                            : 'Sửa tài khoản nhận'}
                        </Button>
                      ) : null}
                    </div>

                    {refund.proofImageUrl ? (
                      <div className="border-t border-border-hairline pt-3">
                        <p className="mb-2 text-badge font-medium text-text-main">
                          Ảnh hóa đơn chuyển tiền từ quản lý kho:
                        </p>
                        <RefundProofImage url={refund.proofImageUrl} />
                      </div>
                    ) : null}
                  </article>
                );
              })}
            </div>
          )
        ) : invoicesQuery.isPending ? (
          <SkeletonList count={3} className="h-32" />
        ) : invoicesQuery.isError ? (
          <ErrorState
            title="Không tải được danh sách hóa đơn"
            onRetry={() => invoicesQuery.refetch()}
          />
        ) : visibleInvoices.length === 0 ? (
          <EmptyState
            title={EMPTY_MESSAGES[tab]}
            description="Hóa đơn sẽ xuất hiện sau khi bạn giữ chỗ hoặc gia hạn thuê kho."
            action={<Button onClick={() => navigate('/my-rentals')}>Xem Kho của tôi</Button>}
          />
        ) : (
          <div className="flex flex-col gap-4">
            {visibleInvoices.map((invoice) => {
              const status = INVOICE_STATUS_DISPLAY[invoice.status];
              const awaitingDeposit =
                invoice.type === 'RENTAL' &&
                invoice.status === 'PENDING' &&
                invoices.some(
                  (sibling) =>
                    String(sibling.rentalId) === String(invoice.rentalId) &&
                    sibling.type === 'DEPOSIT' &&
                    sibling.status === 'PENDING',
                );
              return (
                <article
                  key={invoice.id}
                  className="flex flex-col gap-3 rounded-lg border border-border-hairline bg-surface p-5"
                >
                  <div className="flex flex-wrap items-start justify-between gap-3">
                    <div className="flex flex-col gap-1">
                      <h2 className="text-subsection text-text-main">
                        {INVOICE_TYPE_LABELS[invoice.type]}
                      </h2>
                      <p className="text-table text-text-muted">
                        #{String(invoice.id).slice(0, 8).toUpperCase()} ·{' '}
                        {describeRental(rentals, invoice.rentalId)}
                      </p>
                      {invoice.dueAt ? (
                        <p className="text-table text-text-muted">
                          Hạn thanh toán: {formatDateTime(invoice.dueAt)}
                        </p>
                      ) : null}
                      {awaitingDeposit ? (
                        <p className="text-table text-warning">
                          Thanh toán hóa đơn tiền cọc trước để giữ chỗ; phần tiền thuê này thanh
                          toán khi nhận kho.
                        </p>
                      ) : null}
                    </div>
                    <div className="flex flex-col items-end gap-1">
                      <span className="text-body-medium text-text-main">
                        {formatCurrency(invoice.totalAmount)}
                      </span>
                      <StatusLabel label={status.label} tone={status.tone} />
                    </div>
                  </div>

                  {typeof invoice.depositAmount === 'number' ||
                    typeof invoice.rentAmount === 'number' ? (
                    <dl className="flex flex-wrap gap-x-6 gap-y-1 text-table text-text-muted">
                      {typeof invoice.rentAmount === 'number' ? (
                        <div className="flex gap-2">
                          <dt>Tiền thuê:</dt>
                          <dd className="text-text-main">{formatCurrency(invoice.rentAmount)}</dd>
                        </div>
                      ) : null}
                      {typeof invoice.depositAmount === 'number' ? (
                        <div className="flex gap-2">
                          <dt>Tiền cọc:</dt>
                          <dd className="text-text-main">
                            {formatCurrency(invoice.depositAmount)}
                          </dd>
                        </div>
                      ) : null}
                    </dl>
                  ) : null}

                  {invoice.status === 'PENDING' ? (
                    <div className="border-t border-border-hairline pt-3">
                      <Button
                        size="sm"
                        disabled={awaitingDeposit}
                        isLoading={
                          createVnPayUrl.isPending && payingInvoiceId === String(invoice.id)
                        }
                        onClick={() => handlePay(String(invoice.id))}
                      >
                        {awaitingDeposit
                          ? 'Chờ thanh toán tiền cọc'
                          : invoice.type === 'DEPOSIT'
                            ? 'Thanh toán tiền cọc qua VNPay'
                            : 'Thanh toán qua VNPay'}
                      </Button>
                    </div>
                  ) : null}
                </article>
              );
            })}
          </div>
        )}
      </div>

      {editingRefund ? (
        <Modal
          open
          title={`Tài khoản nhận hoàn tiền #${editingRefund.id}`}
          onClose={() => setEditingRefund(null)}
          footer={
            <>
              <Button
                variant="outline"
                onClick={() => setEditingRefund(null)}
                disabled={updatePayoutAccount.isPending}
              >
                Hủy
              </Button>
              <Button isLoading={updatePayoutAccount.isPending} onClick={handleSaveBankAccount}>
                Lưu tài khoản ngân hàng
              </Button>
            </>
          }
        >
          {bankError ? (
            <p role="alert" className="mb-4 rounded-md border border-danger/20 bg-danger-bg px-3 py-2 text-label text-danger">
              {bankError}
            </p>
          ) : null}
          <BankAccountFields
            value={bankDraft}
            onChange={setBankDraft}
            required
            disabled={updatePayoutAccount.isPending}
          />
        </Modal>
      ) : null}
    </section>
  );
};
