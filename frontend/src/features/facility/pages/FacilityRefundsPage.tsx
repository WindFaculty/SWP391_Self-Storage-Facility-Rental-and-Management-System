import { useMemo, useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { useSession } from '../../../app/providers/useSession'
import { RefundProofImage } from '../../../components/media/RefundProofImage'
import { Button } from '../../../components/ui/Button'
import { EmptyState } from '../../../components/ui/EmptyState'
import { ErrorState } from '../../../components/ui/ErrorState'
import { NoticeBanner } from '../../../components/ui/NoticeBanner'
import { StatusLabel } from '../../../components/ui/StatusLabel'
import { Tabs } from '../../../components/ui/Tabs'
import { formatCurrency, formatDate, formatDateTime, formatNumber } from '../../../lib/format'
import { REFUND_STATUS_DISPLAY, REFUND_TYPE_LABELS } from '../../../lib/statusMappings'
import type { RefundRequest, RefundStatus } from '../../billing/types'
import { listFacilityRefunds } from '../api/refundOpsApi'
import { CompleteRefundModal } from '../components/CompleteRefundModal'
import { ReturnSettlementModal } from '../components/ReturnSettlementModal'
import { RentalStatusLabel } from '../components/StatusLabels'
import { useRentals } from '../hooks/useRentalOps'
import type { Rental, RentalFilters } from '../types'

type PageTab = 'settlements' | 'refunds'

export function FacilityRefundsPage() {
  const { activeFacilityId, facilitiesInScope } = useSession()
  const facilityId = activeFacilityId ?? 0
  const facility = facilitiesInScope.find((item) => item.id === facilityId)

  const [tab, setTab] = useState<PageTab>('refunds')
  const [statusFilter, setStatusFilter] = useState<RefundStatus | ''>('')
  const [settlingRental, setSettlingRental] = useState<Rental | null>(null)
  const [completingRefund, setCompletingRefund] = useState<RefundRequest | null>(null)
  const [notice, setNotice] = useState<string | null>(null)

  const rentalFilters: RentalFilters = useMemo(
    () => ({ facilityId, tab: 'all', search: '', paymentState: null, unitTypeId: null }),
    [facilityId],
  )
  const rentalsQuery = useRentals(rentalFilters)

  const refundsQuery = useQuery({
    queryKey: ['ops', 'refunds', facilityId, statusFilter],
    queryFn: () =>
      listFacilityRefunds({
        facilityId,
        status: statusFilter || null,
      }),
    enabled: facilityId > 0,
  })

  const eligibleRentals = useMemo(() => {
    const priority: Record<string, number> = {
      RETURN_REQUESTED: 0,
      RETURNED: 1,
      OVERDUE: 2,
      ACTIVE: 3,
    }
    return rentalsQuery.rentals
      .filter(
        (r) =>
          r.status === 'RETURN_REQUESTED' ||
          r.status === 'OVERDUE' ||
          r.status === 'ACTIVE' ||
          (r.status === 'RETURNED' && !r.settledAt),
      )
      .sort((a, b) => (priority[a.status] ?? 9) - (priority[b.status] ?? 9))
  }, [rentalsQuery.rentals])

  const refundData = refundsQuery.data
  const refunds = refundData?.items ?? []

  const reloadAll = async () => {
    await Promise.all([rentalsQuery.reload(), refundsQuery.refetch()])
  }

  return (
    <div>
      <div>
        <p className="text-badge-caption uppercase tracking-wider text-text-muted">Cơ sở vận hành</p>
        <h1 className="mt-1 text-page-title text-text-main">
          Hoàn tiền &amp; Quyết toán trả kho{facility ? ` — ${facility.name}` : ''}
        </h1>
        <p className="mt-space-xs text-body-default text-text-muted">
          Kiểm tra hư hại, khấu trừ phí phát sinh khi nhận kho và tải lên hóa đơn chuyển tiền hoàn
          trả khách hàng.
        </p>
      </div>

      <NoticeBanner message={notice} onDismiss={() => setNotice(null)} />

      <div className="mt-space-lg grid grid-cols-2 xl:grid-cols-4 gap-space-md">
        <div className="bg-surface rounded-xl border border-border-hairline p-space-xl">
          <p className="text-label-help text-text-muted">Chờ nhận kho / quyết toán</p>
          <p className="mt-1 text-kpi-metric tabular-nums text-text-main">
            {formatNumber(eligibleRentals.length)}
          </p>
          <p className="mt-1 text-badge-caption text-text-muted">HĐ đang thuê, quá hạn hoặc đã trả</p>
        </div>
        <div className="bg-surface rounded-xl border border-border-hairline p-space-xl">
          <p className="text-label-help text-text-muted">Chờ chuyển khoản</p>
          <p className="mt-1 text-kpi-metric tabular-nums text-primary">
            {formatNumber(refundData?.pendingTransferCount ?? 0)}
          </p>
          <p className="mt-1 text-badge-caption text-text-muted">Đã có STK ngân hàng</p>
        </div>
        <div className="bg-surface rounded-xl border border-border-hairline p-space-xl">
          <p className="text-label-help text-text-muted">Chờ khách điền STK</p>
          <p className="mt-1 text-kpi-metric tabular-nums text-warning">
            {formatNumber(refundData?.awaitingBankInfoCount ?? 0)}
          </p>
          <p className="mt-1 text-badge-caption text-text-muted">Khách chưa cung cấp STK</p>
        </div>
        <div className="bg-surface rounded-xl border border-border-hairline p-space-xl">
          <p className="text-label-help text-text-muted">Đã hoàn tất</p>
          <p className="mt-1 text-kpi-metric tabular-nums text-text-main">
            {formatNumber(refundData?.completedCount ?? 0)}
          </p>
          <p className="mt-1 text-badge-caption text-text-muted">Đã đính kèm ảnh hóa đơn</p>
        </div>
      </div>

      <div className="mt-space-xl">
        <Tabs
          active={tab}
          onChange={(id) => setTab(id as PageTab)}
          items={[
            { id: 'refunds', label: 'Phiếu hoàn tiền', count: refunds.length },
            { id: 'settlements', label: 'Nhận kho & Quyết toán', count: eligibleRentals.length },
          ]}
        />
      </div>

      {tab === 'refunds' ? (
        <div className="mt-space-lg">
          <div className="flex flex-wrap items-center gap-2">
            {(
              [
                { value: '', label: 'Tất cả' },
                { value: 'PENDING_TRANSFER', label: 'Chờ chuyển khoản' },
                { value: 'AWAITING_BANK_INFO', label: 'Chờ khách điền STK' },
                { value: 'COMPLETED', label: 'Đã hoàn tiền' },
              ] as const
            ).map((opt) => (
              <button
                key={opt.value || 'all'}
                type="button"
                onClick={() => setStatusFilter(opt.value)}
                className={`h-9 rounded-lg px-3 text-label-help font-medium transition-colors ${
                  statusFilter === opt.value
                    ? 'bg-primary text-on-primary'
                    : 'border border-border-hairline bg-surface text-text-muted hover:text-text-main'
                }`}
              >
                {opt.label}
              </button>
            ))}
          </div>

          <div className="mt-space-md">
            {refundsQuery.isPending ? (
              <div className="space-y-3">
                <div className="h-32 rounded-xl bg-surface-muted animate-pulse" />
                <div className="h-32 rounded-xl bg-surface-muted animate-pulse" />
              </div>
            ) : refundsQuery.isError ? (
              <ErrorState
                title="Không tải được danh sách phiếu hoàn tiền"
                onRetry={() => void refundsQuery.refetch()}
              />
            ) : refunds.length === 0 ? (
              <EmptyState
                title="Chưa có phiếu hoàn tiền nào"
                description="Khi quyết toán trả kho có số dư hoàn lại hoặc có giao dịch thanh toán trễ, phiếu sẽ xuất hiện tại đây."
              />
            ) : (
              <div className="flex flex-col gap-4">
                {refunds.map((refund) => {
                  const statusDisplay = REFUND_STATUS_DISPLAY[refund.status]
                  return (
                    <article
                      key={refund.id}
                      className="rounded-xl border border-border-hairline bg-surface p-space-xl"
                    >
                      <div className="flex flex-wrap items-start justify-between gap-3">
                        <div>
                          <div className="flex flex-wrap items-center gap-2">
                            <h2 className="text-subsection text-text-main">
                              Phiếu #{refund.id} · Hợp đồng #{refund.rentalId} ({refund.unitCode ?? '—'})
                            </h2>
                            <StatusLabel label={statusDisplay.label} tone={statusDisplay.tone} />
                          </div>
                          <p className="mt-1 text-table text-text-muted">
                            {REFUND_TYPE_LABELS[refund.refundType]} · Khách hàng:{' '}
                            <strong className="text-text-main">
                              {refund.customerName ?? '—'}
                            </strong>
                            {refund.customerPhone ? ` (${refund.customerPhone})` : ''}
                          </p>
                          <p className="mt-0.5 text-badge text-text-muted">
                            Tạo lúc {formatDateTime(refund.createdAt)}
                            {refund.completedAt
                              ? ` · Hoàn tất ${formatDateTime(refund.completedAt)}`
                              : ''}
                          </p>
                        </div>

                        <div className="text-right">
                          <p className="text-badge text-text-muted">Số tiền hoàn trả</p>
                          <p className="text-kpi-metric tabular-nums text-primary">
                            {formatCurrency(refund.netRefundAmount)}
                          </p>
                        </div>
                      </div>

                      <div className="mt-space-md grid grid-cols-1 gap-4 border-t border-border-hairline pt-space-md lg:grid-cols-2">
                        <dl className="space-y-1 text-table">
                          <div className="flex justify-between gap-3">
                            <dt className="text-text-muted">Hoàn trước khấu trừ</dt>
                            <dd className="tabular-nums text-text-main">
                              {formatCurrency(refund.grossRefundAmount)}
                            </dd>
                          </div>
                          {refund.forfeitedDepositAmount > 0 ? (
                            <div className="flex justify-between gap-3">
                              <dt className="text-text-muted">Tiền cọc bị mất (trả sớm)</dt>
                              <dd className="tabular-nums text-danger">
                                {formatCurrency(refund.forfeitedDepositAmount)}
                              </dd>
                            </div>
                          ) : null}
                          <div className="flex justify-between gap-3">
                            <dt className="text-text-muted">Tổng phí hư hại / quá hạn / hủy</dt>
                            <dd className="tabular-nums text-danger">
                              −{formatCurrency(refund.deductionAmount)}
                            </dd>
                          </div>
                          {refund.deductions.map((item) => (
                            <div key={item.id} className="flex justify-between gap-3 pl-3 text-badge text-text-muted">
                              <span>• {item.description}</span>
                              <span className="tabular-nums">−{formatCurrency(item.amount)}</span>
                            </div>
                          ))}
                        </dl>

                        <div className="flex flex-col justify-between gap-3 rounded-lg border border-border-hairline bg-surface-muted/40 p-3 text-table">
                          {refund.bankAccountNo ? (
                            <div>
                              <p className="text-badge text-text-muted">Tài khoản ngân hàng khách hàng</p>
                              <p className="mt-0.5 font-medium text-text-main">
                                {refund.bankName} · {refund.bankAccountNo}
                              </p>
                              <p className="text-text-main">{refund.bankAccountHolder}</p>
                            </div>
                          ) : (
                            <p className="text-warning">
                              Khách chưa nhập số tài khoản ngân hàng nhận tiền.
                            </p>
                          )}

                          {refund.status === 'PENDING_TRANSFER' ? (
                            <div>
                              <Button
                                size="sm"
                                onClick={() => setCompletingRefund(refund)}
                              >
                                Upload hóa đơn &amp; Hoàn tiền
                              </Button>
                            </div>
                          ) : refund.proofImageUrl ? (
                            <div>
                              <p className="mb-1 text-badge text-text-muted">
                                Chứng từ đã gửi{refund.transferReference ? ` (${refund.transferReference})` : ''}:
                              </p>
                              <RefundProofImage url={refund.proofImageUrl} />
                            </div>
                          ) : null}
                        </div>
                      </div>
                    </article>
                  )
                })}
              </div>
            )}
          </div>
        </div>
      ) : (
        <div className="mt-space-lg bg-surface rounded-xl border border-border-hairline overflow-hidden">
          {rentalsQuery.loading ? (
            <div className="p-space-lg space-y-3">
              <div className="h-12 rounded-lg bg-surface-muted animate-pulse" />
              <div className="h-12 rounded-lg bg-surface-muted animate-pulse" />
            </div>
          ) : eligibleRentals.length === 0 ? (
            <EmptyState
              title="Không có hợp đồng chờ quyết toán"
              description="Tất cả hợp đồng đủ điều kiện đã được quyết toán hoàn tiền."
            />
          ) : (
            <div className="overflow-x-auto">
              <table className="w-full border-collapse text-ui-table">
                <thead>
                  <tr className="bg-surface-muted text-left text-text-muted">
                    <th scope="col" className="px-space-lg py-space-md font-semibold">Mã HĐ</th>
                    <th scope="col" className="px-space-lg py-space-md font-semibold">Khách hàng</th>
                    <th scope="col" className="px-space-lg py-space-md font-semibold">Kho</th>
                    <th scope="col" className="px-space-lg py-space-md font-semibold">Kỳ hạn</th>
                    <th scope="col" className="px-space-lg py-space-md font-semibold">Trạng thái</th>
                    <th scope="col" className="px-space-lg py-space-md font-semibold text-right">Thao tác</th>
                  </tr>
                </thead>
                <tbody>
                  {eligibleRentals.map((rental) => (
                    <tr key={rental.id} className="border-b border-border-subtle last:border-b-0">
                      <td className="px-space-lg py-space-md font-medium text-text-main">
                        #{rental.id}
                      </td>
                      <td className="px-space-lg py-space-md">
                        <span className="block text-text-main">{rental.customerName}</span>
                        <span className="block text-badge-caption text-text-muted">
                          {rental.customerPhone ?? '—'}
                        </span>
                      </td>
                      <td className="px-space-lg py-space-md">
                        {rental.unitCode} · {rental.unitTypeName}
                      </td>
                      <td className="px-space-lg py-space-md">
                        {formatDate(rental.startDate)} – {formatDate(rental.endDate)}
                      </td>
                      <td className="px-space-lg py-space-md">
                        <RentalStatusLabel status={rental.status} />
                      </td>
                      <td className="px-space-lg py-space-md text-right">
                        <Button compact onClick={() => setSettlingRental(rental)}>
                          Nhận kho &amp; Quyết toán
                        </Button>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
          )}
        </div>
      )}

      {settlingRental ? (
        <ReturnSettlementModal
          rental={settlingRental}
          onClose={() => setSettlingRental(null)}
          onCompleted={(message) => {
            setSettlingRental(null)
            setNotice(message)
            setTab('refunds')
            void reloadAll()
          }}
        />
      ) : null}

      {completingRefund ? (
        <CompleteRefundModal
          refund={completingRefund}
          onClose={() => setCompletingRefund(null)}
          onCompleted={(updated) => {
            setCompletingRefund(null)
            setNotice(
              `Đã xác nhận hoàn tiền ${formatCurrency(updated.netRefundAmount)} cho phiếu #${updated.id}.`,
            )
            void reloadAll()
          }}
        />
      ) : null}
    </div>
  )
}
