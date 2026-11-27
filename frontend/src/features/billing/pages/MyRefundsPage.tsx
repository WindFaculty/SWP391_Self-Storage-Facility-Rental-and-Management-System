import { useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { ApiError } from '../../../api/client';
import { RefundProofImage } from '../../../components/media/RefundProofImage';
import { Button } from '../../../components/ui/Button';
import { EmptyState } from '../../../components/ui/EmptyState';
import { ErrorState } from '../../../components/ui/ErrorState';
import { NoticeBanner } from '../../../components/ui/NoticeBanner';
import { SkeletonList } from '../../../components/ui/Skeleton';
import { StatusLabel } from '../../../components/ui/StatusLabel';
import { formatCurrency, formatDateTime } from '../../../lib/format';
import { REFUND_STATUS_DISPLAY, REFUND_TYPE_LABELS } from '../../../lib/statusMappings';
import { BankAccountFields, type BankAccountDraft } from '../components/BankAccountFields';
import { useMyRefunds, useUpdatePayoutAccount } from '../hooks/useRefunds';
import type { RefundRequest } from '../types';

export const MyRefundsPage = () => {
  const navigate = useNavigate();
  const refundsQuery = useMyRefunds();
  const updatePayoutAccount = useUpdatePayoutAccount();

  const [drafts, setDrafts] = useState<Record<number, BankAccountDraft>>({});
  const [editingId, setEditingId] = useState<number | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [errorById, setErrorById] = useState<Record<number, string>>({});

  const refunds = refundsQuery.data ?? [];

  const getDraft = (refund: RefundRequest): BankAccountDraft =>
    drafts[refund.id] ?? {
      bankName: refund.bankName ?? '',
      bankAccountNo: refund.bankAccountNo ?? '',
      bankAccountHolder: refund.bankAccountHolder ?? '',
    };

  const handleSave = (refund: RefundRequest) => {
    const draft = getDraft(refund);
    if (
      !draft.bankName.trim() ||
      !draft.bankAccountNo.trim() ||
      !draft.bankAccountHolder.trim()
    ) {
      setErrorById((prev) => ({
        ...prev,
        [refund.id]: 'Vui lòng nhập đầy đủ tên ngân hàng, số tài khoản và tên chủ tài khoản.',
      }));
      return;
    }

    setErrorById((prev) => {
      const next = { ...prev };
      delete next[refund.id];
      return next;
    });

    updatePayoutAccount.mutate(
      {
        refundId: refund.id,
        payload: {
          bankName: draft.bankName.trim(),
          bankAccountNo: draft.bankAccountNo.trim(),
          bankAccountHolder: draft.bankAccountHolder.trim(),
        },
      },
      {
        onSuccess: () => {
          setEditingId(null);
          setNotice(`Đã cập nhật tài khoản ngân hàng cho phiếu hoàn tiền #${refund.id}.`);
        },
        onError: (err) => {
          setErrorById((prev) => ({
            ...prev,
            [refund.id]:
              err instanceof ApiError ? err.message : 'Không cập nhật được tài khoản ngân hàng.',
          }));
        },
      },
    );
  };

  return (
    <section className="page-container px-4 py-10 sm:px-6 lg:px-10">
      <div className="flex flex-wrap items-end justify-between gap-4">
        <div>
          <h1 className="text-page-title text-text-main">Hoàn tiền &amp; Tài khoản nhận tiền</h1>
          <p className="mt-2 text-body text-text-muted">
            Nhập hoặc cập nhật số tài khoản ngân hàng cho các kho đã trả nhưng quản lý chưa chuyển
            tiền.
          </p>
        </div>
        <Button variant="outline" size="sm" onClick={() => navigate('/my-rentals')}>
          Về Kho của tôi
        </Button>
      </div>

      <NoticeBanner message={notice} onDismiss={() => setNotice(null)} />

      <div className="mt-6">
        {refundsQuery.isPending ? (
          <SkeletonList count={2} className="h-40" />
        ) : refundsQuery.isError ? (
          <ErrorState
            title="Không tải được danh sách hoàn tiền"
            onRetry={() => refundsQuery.refetch()}
          />
        ) : refunds.length === 0 ? (
          <EmptyState
            title="Bạn chưa có khoản hoàn tiền nào."
            description="Khi bạn trả kho sớm, hết hạn nhận lại cọc hoặc hủy đặt chỗ có hoàn tiền, phiếu sẽ hiển thị tại đây."
            action={<Button onClick={() => navigate('/my-rentals')}>Xem Kho của tôi</Button>}
          />
        ) : (
          <div className="flex flex-col gap-4">
            {refunds.map((refund) => {
              const statusDisplay = REFUND_STATUS_DISPLAY[refund.status];
              const canEditBank =
                refund.status === 'AWAITING_BANK_INFO' || refund.status === 'PENDING_TRANSFER';
              const isEditing = refund.status === 'AWAITING_BANK_INFO' || editingId === refund.id;
              const error = errorById[refund.id];

              return (
                <article
                  key={refund.id}
                  className="flex flex-col gap-4 rounded-lg border border-border-hairline bg-surface p-5"
                >
                  <div className="flex flex-wrap items-start justify-between gap-3">
                    <div>
                      <div className="flex flex-wrap items-center gap-2">
                        <h2 className="text-subsection text-text-main">
                          Phiếu #{refund.id} · Hợp đồng #{refund.rentalId}
                          {refund.unitCode ? ` (${refund.unitCode})` : ''}
                        </h2>
                        <StatusLabel label={statusDisplay.label} tone={statusDisplay.tone} />
                      </div>
                      <p className="mt-1 text-table text-text-muted">
                        {REFUND_TYPE_LABELS[refund.refundType]}
                        {refund.facilityName ? ` · ${refund.facilityName}` : ''}
                      </p>
                      <p className="mt-0.5 text-badge text-text-muted">
                        Tạo lúc {formatDateTime(refund.createdAt)}
                        {refund.completedAt
                          ? ` · Hoàn tất ${formatDateTime(refund.completedAt)}`
                          : ''}
                      </p>
                    </div>

                    <div className="text-right">
                      <p className="text-badge text-text-muted">Số tiền được hoàn</p>
                      <p className="text-kpi-metric tabular-nums text-primary">
                        {formatCurrency(refund.netRefundAmount)}
                      </p>
                    </div>
                  </div>

                  {error ? (
                    <p
                      role="alert"
                      className="rounded-md border border-danger/20 bg-danger-bg px-3 py-2 text-label text-danger"
                    >
                      {error}
                    </p>
                  ) : null}

                  {canEditBank ? (
                    isEditing ? (
                      <div className="flex flex-col gap-3">
                        <BankAccountFields
                          value={getDraft(refund)}
                          onChange={(next) =>
                            setDrafts((prev) => ({ ...prev, [refund.id]: next }))
                          }
                          required
                          disabled={updatePayoutAccount.isPending}
                        />
                        <div className="flex flex-wrap justify-end gap-2">
                          {refund.status === 'PENDING_TRANSFER' ? (
                            <Button
                              variant="outline"
                              size="sm"
                              disabled={updatePayoutAccount.isPending}
                              onClick={() => setEditingId(null)}
                            >
                              Hủy
                            </Button>
                          ) : null}
                          <Button
                            size="sm"
                            isLoading={updatePayoutAccount.isPending}
                            onClick={() => handleSave(refund)}
                          >
                            Lưu tài khoản ngân hàng
                          </Button>
                        </div>
                      </div>
                    ) : (
                      <div className="flex flex-wrap items-center justify-between gap-3 rounded-md border border-border-hairline bg-surface-muted/40 p-3 text-table">
                        <p className="text-text-muted">
                          Tài khoản nhận:{' '}
                          <strong className="text-text-main">
                            {refund.bankName} · {refund.bankAccountNo} · {refund.bankAccountHolder}
                          </strong>
                        </p>
                        <Button
                          variant="outline"
                          size="sm"
                          onClick={() => setEditingId(refund.id)}
                        >
                          Nhập lại tài khoản ngân hàng
                        </Button>
                      </div>
                    )
                  ) : null}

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
        )}
      </div>
    </section>
  );
};
