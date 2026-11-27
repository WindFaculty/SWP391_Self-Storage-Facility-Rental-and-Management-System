import { useMemo, useState } from 'react'
import { useQuery } from '@tanstack/react-query'
import { Plus, Trash2 } from 'lucide-react'
import { ApiError } from '../../../api/client'
import { Button } from '../../../components/ui/Button'
import { Input } from '../../../components/ui/Input'
import { LoadingSpinner } from '../../../components/ui/LoadingSpinner'
import { Modal } from '../../../components/ui/Modal'
import { formatCurrency, formatDate } from '../../../lib/format'
import { REFUND_TYPE_LABELS } from '../../../lib/statusMappings'
import type { SettlementResponse } from '../../billing/types'
import { todayIso } from '../../catalog/lib/rentalRange'
import { completeReturnSettlement, getSettlementPreview } from '../api/refundOpsApi'
import type { Rental } from '../types'

interface FeeDraftRow {
  key: string
  feeTypeId: string
  description: string
  amount: string
}

interface ReturnSettlementModalProps {
  rental: Rental
  onClose: () => void
  onCompleted: (message: string, result: SettlementResponse) => void
}

export function ReturnSettlementModal({
  rental,
  onClose,
  onCompleted,
}: ReturnSettlementModalProps) {
  const [returnDate, setReturnDate] = useState(todayIso())
  const [returnCondition, setReturnCondition] = useState(rental.returnCondition ?? '')
  const [unitInspectionResult, setUnitInspectionResult] = useState<'PASS' | 'FAIL' | ''>('PASS')
  const [feeRows, setFeeRows] = useState<FeeDraftRow[]>([])
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)

  const previewQuery = useQuery({
    queryKey: ['ops', 'settlement-preview', rental.id, returnDate],
    queryFn: () => getSettlementPreview(rental.id, returnDate),
  })

  const preview = previewQuery.data
  const calc = preview?.calculation

  const addedFeeTotal = useMemo(
    () =>
      feeRows.reduce((sum, row) => {
        const num = Number(row.amount)
        return sum + (Number.isFinite(num) && num > 0 ? num : 0)
      }, 0),
    [feeRows],
  )

  const grossRefund = calc?.estimatedGrossRefund ?? 0
  const unpaidExisting = calc?.unpaidFeesAmount ?? 0
  const totalDeduction = unpaidExisting + addedFeeTotal
  const netRefund = Math.max(0, grossRefund - totalDeduction)
  const remainingOwed = Math.max(0, totalDeduction - grossRefund)

  const addFeeRow = () => {
    const defaultType = preview?.feeTypes[0]
    setFeeRows((current) => [
      ...current,
      {
        key: `${Date.now()}-${current.length}`,
        feeTypeId: defaultType ? String(defaultType.id) : '',
        description: defaultType?.name ?? 'Phí hư hại kho',
        amount: defaultType ? String(defaultType.defaultAmount) : '0',
      },
    ])
  }

  const updateRow = (key: string, patch: Partial<FeeDraftRow>) => {
    setFeeRows((current) =>
      current.map((row) => (row.key === key ? { ...row, ...patch } : row)),
    )
  }

  const removeRow = (key: string) => {
    setFeeRows((current) => current.filter((row) => row.key !== key))
  }

  const handleSubmit = async () => {
    if (rental.status !== 'RETURNED' && !returnCondition.trim()) {
      setError('Vui lòng ghi nhận tình trạng kho khi nhận trả.')
      return
    }
    for (const row of feeRows) {
      const amount = Number(row.amount)
      if (!Number.isFinite(amount) || amount < 0) {
        setError('Số tiền phí hư hại không hợp lệ.')
        return
      }
      if (amount > 0 && !row.description.trim()) {
        setError('Vui lòng nhập mô tả cho từng khoản phí hư hại.')
        return
      }
    }

    setBusy(true)
    setError(null)
    try {
      const result = await completeReturnSettlement(rental.id, {
        returnDate,
        returnCondition: returnCondition.trim(),
        unitInspectionResult: unitInspectionResult || undefined,
        feeItems: feeRows
          .filter((row) => Number(row.amount) > 0)
          .map((row) => ({
            feeTypeId: row.feeTypeId ? Number(row.feeTypeId) : null,
            description: row.description.trim(),
            amount: Number(row.amount),
          })),
      })

      const msg =
        result.netRefundAmount > 0
          ? `Đã quyết toán hợp đồng #${rental.id}. Tạo phiếu hoàn tiền ${formatCurrency(result.netRefundAmount)}.`
          : result.remainingOwedAmount > 0
            ? `Đã quyết toán hợp đồng #${rental.id}. Không hoàn tiền; khách cần đóng bù ${formatCurrency(result.remainingOwedAmount)}.`
            : `Đã quyết toán hợp đồng #${rental.id}. Đã cấn trừ đủ các khoản phí.`
      onCompleted(msg, result)
    } catch (err) {
      setError(
        err instanceof ApiError
          ? err.message
          : 'Không thể hoàn tất quyết toán trả kho. Vui lòng thử lại.',
      )
      setBusy(false)
    }
  }

  return (
    <Modal
      open
      title={`Nhận kho & Quyết toán #${rental.id} (${rental.unitCode})`}
      onClose={onClose}
      footer={
        <>
          <Button variant="outline" onClick={onClose} disabled={busy}>
            Hủy
          </Button>
          <Button
            isLoading={busy}
            disabled={previewQuery.isPending || Boolean(preview?.alreadySettled)}
            onClick={() => void handleSubmit()}
          >
            Xác nhận nhận kho &amp; lập quyết toán
          </Button>
        </>
      }
    >
      {error ? (
        <p role="alert" className="mb-4 rounded-md border border-danger/20 bg-danger-bg px-3 py-2 text-label text-danger">
          {error}
        </p>
      ) : null}

      {previewQuery.isPending ? (
        <div className="flex items-center justify-center gap-3 py-10 text-table text-text-muted">
          <LoadingSpinner />
          <span>Đang tải dữ liệu quyết toán…</span>
        </div>
      ) : previewQuery.isError || !preview || !calc ? (
        <p role="alert" className="text-table text-danger">
          Không tải được thông tin quyết toán cho hợp đồng này.
        </p>
      ) : preview.alreadySettled ? (
        <p className="rounded-md border border-border-hairline bg-surface-muted p-4 text-table text-text-main">
          Hợp đồng này đã được quyết toán trước đó.
        </p>
      ) : (
        <div className="flex flex-col gap-4">
          <div className="rounded-lg border border-border-hairline bg-surface-muted/40 p-3 text-table">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <span className="font-medium text-text-main">
                {preview.customerName ?? rental.customerName} · {preview.unitCode}
              </span>
              <span className="font-medium text-primary">
                {REFUND_TYPE_LABELS[calc.refundType]}
              </span>
            </div>
            <p className="mt-1 text-badge text-text-muted">
              Hợp đồng: {formatDate(calc.startDate)} – {formatDate(calc.endDate)} · Báo trước:{' '}
              {calc.returnNoticeDays} ngày
            </p>
          </div>

          <Input
            label="Ngày trả kho thực tế"
            type="date"
            value={returnDate}
            onChange={(event) => setReturnDate(event.target.value)}
          />

          <dl className="space-y-1.5 rounded-lg border border-border-hairline p-3 text-table">
            <div className="flex justify-between gap-3">
              <dt className="text-text-muted">Tiền thuê (không gồm cọc)</dt>
              <dd className="tabular-nums text-text-main">{formatCurrency(calc.totalRentAmount)}</dd>
            </div>
            <div className="flex justify-between gap-3">
              <dt className="text-text-muted">Tiền cọc đã đóng</dt>
              <dd className="tabular-nums text-text-main">
                {formatCurrency(calc.depositPaidAmount)}
                {calc.forfeitedDepositAmount > 0 ? ' (mất do trả sớm)' : ''}
              </dd>
            </div>
            {calc.refundType === 'EARLY_RETURN' ? (
              <div className="flex justify-between gap-3">
                <dt className="text-text-muted">
                  Tiền sử dụng ({calc.usedDays}/{calc.totalDays} ngày)
                </dt>
                <dd className="tabular-nums text-text-main">
                  −{formatCurrency(calc.usedRentAmount)}
                </dd>
              </div>
            ) : null}
            <div className="flex justify-between gap-3 border-t border-border-hairline pt-2 font-medium">
              <dt className="text-text-main">Hoàn lại trước khi trừ phí</dt>
              <dd className="tabular-nums text-text-main">{formatCurrency(grossRefund)}</dd>
            </div>
          </dl>

          {calc.unpaidInvoices.length > 0 ? (
            <div className="rounded-lg border border-warning/30 bg-warning-bg/40 p-3 text-badge">
              <p className="font-medium text-text-main">
                Hóa đơn quá hạn / phụ phí chưa thanh toán (tự động khấu trừ):
              </p>
              <ul className="mt-1 space-y-1 text-text-muted">
                {calc.unpaidInvoices.map((inv) => (
                  <li key={inv.id} className="flex justify-between gap-2">
                    <span>{inv.description ?? inv.type}</span>
                    <span className="tabular-nums text-danger">
                      −{formatCurrency(inv.totalAmount)}
                    </span>
                  </li>
                ))}
              </ul>
            </div>
          ) : null}

          <div className="flex flex-col gap-2">
            <div className="flex items-center justify-between gap-2">
              <span className="text-label font-medium text-text-main">
                Kiểm tra hư hại &amp; Các khoản phí phát sinh
              </span>
              <Button variant="outline" size="sm" icon={Plus} onClick={addFeeRow}>
                Thêm khoản phí
              </Button>
            </div>

            {feeRows.length === 0 ? (
              <p className="text-badge text-text-muted">
                Chưa có khoản phí hư hại nào được thêm. Nếu kho nguyên vẹn, giữ trống danh sách này.
              </p>
            ) : (
              <div className="flex flex-col gap-2">
                {feeRows.map((row) => (
                  <div
                    key={row.key}
                    className="flex flex-col gap-2 rounded-md border border-border-hairline p-3"
                  >
                    <div className="flex flex-wrap items-center gap-2">
                      <select
                        aria-label="Loại phụ phí"
                        value={row.feeTypeId}
                        onChange={(event) => {
                          const selected = preview.feeTypes.find(
                            (ft) => String(ft.id) === event.target.value,
                          )
                          updateRow(row.key, {
                            feeTypeId: event.target.value,
                            description: selected ? selected.name : row.description,
                            amount: selected ? String(selected.defaultAmount) : row.amount,
                          })
                        }}
                        className="h-9 flex-1 rounded-md border border-border-hairline bg-surface px-2.5 text-table text-text-main"
                      >
                        <option value="">Tùy chọn (Hư hại khác)</option>
                        {preview.feeTypes.map((ft) => (
                          <option key={ft.id} value={ft.id}>
                            {ft.name} ({formatCurrency(ft.defaultAmount)})
                          </option>
                        ))}
                      </select>
                      <button
                        type="button"
                        aria-label="Xóa khoản phí"
                        onClick={() => removeRow(row.key)}
                        className="rounded p-1.5 text-text-muted hover:bg-surface-muted hover:text-danger"
                      >
                        <Trash2 className="size-4" aria-hidden="true" />
                      </button>
                    </div>
                    <div className="grid grid-cols-1 gap-2 sm:grid-cols-3">
                      <input
                        type="text"
                        placeholder="Mô tả hư hại / phụ phí"
                        value={row.description}
                        onChange={(event) =>
                          updateRow(row.key, { description: event.target.value })
                        }
                        className="h-9 rounded-md border border-border-hairline bg-surface px-2.5 text-table text-text-main sm:col-span-2"
                      />
                      <input
                        type="number"
                        min={0}
                        step={10000}
                        placeholder="Số tiền"
                        value={row.amount}
                        onChange={(event) => updateRow(row.key, { amount: event.target.value })}
                        className="h-9 rounded-md border border-border-hairline bg-surface px-2.5 text-right text-table tabular-nums text-text-main"
                      />
                    </div>
                  </div>
                ))}
              </div>
            )}
          </div>

          <div className="flex flex-col gap-2">
            <label htmlFor="settlement-condition" className="text-label text-text-main">
              Ghi chú tình trạng kho khi nhận trả{rental.status !== 'RETURNED' ? ' *' : ''}
            </label>
            <textarea
              id="settlement-condition"
              rows={2}
              value={returnCondition}
              onChange={(event) => setReturnCondition(event.target.value)}
              placeholder="Ví dụ: Đã dọn sạch đồ, khóa cửa bình thường / hoặc mô tả hư hại cụ thể"
              className="w-full rounded-md border border-border-hairline bg-surface px-3 py-2 text-body text-text-main focus:border-primary focus:outline-none"
            />
          </div>

          <div className="flex flex-col gap-1.5">
            <label htmlFor="settlement-inspection" className="text-label text-text-main">
              Trạng thái ô kho sau kiểm tra
            </label>
            <select
              id="settlement-inspection"
              value={unitInspectionResult}
              onChange={(event) =>
                setUnitInspectionResult(event.target.value as 'PASS' | 'FAIL' | '')
              }
              className="h-10 rounded-md border border-border-hairline bg-surface px-3 text-table text-text-main"
            >
              <option value="PASS">Đạt chuẩn — Mở bán lại (AVAILABLE)</option>
              <option value="FAIL">Có hư hại — Chuyển bảo trì (MAINTENANCE)</option>
              <option value="">Giữ ở trạng thái chờ kiểm định (INSPECTION)</option>
            </select>
          </div>

          <div className="rounded-lg border border-primary/25 bg-forest-tint/30 p-3 text-table">
            <div className="flex justify-between gap-2">
              <span className="text-text-muted">Tổng khấu trừ (quá hạn + hư hại)</span>
              <span className="tabular-nums text-danger">−{formatCurrency(totalDeduction)}</span>
            </div>
            {remainingOwed > 0 ? (
              <div className="mt-1 flex justify-between gap-2 font-medium">
                <span className="text-danger">Khách cần thanh toán bù</span>
                <span className="tabular-nums text-danger">{formatCurrency(remainingOwed)}</span>
              </div>
            ) : (
              <div className="mt-1 flex justify-between gap-2 font-medium">
                <span className="text-text-main">Số tiền cần chuyển trả khách</span>
                <span className="tabular-nums text-primary">{formatCurrency(netRefund)}</span>
              </div>
            )}
            {netRefund > 0 ? (
              <p className="mt-1.5 text-badge text-text-muted">
                {preview.bankAccountNo
                  ? `STK khách: ${preview.bankName} · ${preview.bankAccountNo} · ${preview.bankAccountHolder}`
                  : 'Khách chưa cung cấp STK ngân hàng; hệ thống sẽ tạo phiếu trạng thái Chờ điền STK.'}
              </p>
            ) : null}
          </div>
        </div>
      )}
    </Modal>
  )
}
