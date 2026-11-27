import { useEffect, useState } from 'react'
import { ApiError } from '../../../api/client'
import { MAX_IMAGE_BYTES } from '../../../components/media/images'
import { Button } from '../../../components/ui/Button'
import { Input } from '../../../components/ui/Input'
import { Modal } from '../../../components/ui/Modal'
import { formatCurrency } from '../../../lib/format'
import { REFUND_TYPE_LABELS } from '../../../lib/statusMappings'
import type { RefundRequest } from '../../billing/types'
import { completeRefundTransfer } from '../api/refundOpsApi'

interface CompleteRefundModalProps {
  refund: RefundRequest
  onClose: () => void
  onCompleted: (updated: RefundRequest) => void
}

export function CompleteRefundModal({ refund, onClose, onCompleted }: CompleteRefundModalProps) {
  const [transferReference, setTransferReference] = useState('')
  const [note, setNote] = useState('')
  const [file, setFile] = useState<File | null>(null)
  const [previewUrl, setPreviewUrl] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)

  useEffect(() => {
    return () => {
      if (previewUrl) URL.revokeObjectURL(previewUrl)
    }
  }, [previewUrl])

  const handleFileChange = (selected: File | null) => {
    if (!selected) {
      setFile(null)
      setPreviewUrl(null)
      return
    }
    if (!['image/jpeg', 'image/png'].includes(selected.type)) {
      setError('Chỉ chấp nhận ảnh hóa đơn chuyển tiền định dạng JPEG hoặc PNG.')
      setFile(null)
      setPreviewUrl(null)
      return
    }
    if (selected.size <= 0 || selected.size > MAX_IMAGE_BYTES) {
      setError('Ảnh hóa đơn chuyển tiền phải có dung lượng tối đa 5 MiB.')
      setFile(null)
      setPreviewUrl(null)
      return
    }
    setError(null)
    setFile(selected)
    setPreviewUrl(URL.createObjectURL(selected))
  }

  const handleSubmit = async () => {
    if (!file) {
      setError('Bắt buộc phải tải lên ảnh hóa đơn chuyển tiền trước khi xác nhận hoàn tất.')
      return
    }
    setBusy(true)
    setError(null)
    try {
      const updated = await completeRefundTransfer(
        refund.id,
        {
          transferReference: transferReference.trim() || undefined,
          note: note.trim() || undefined,
        },
        file,
      )
      onCompleted(updated)
    } catch (err) {
      setError(
        err instanceof ApiError ? err.message : 'Không xác nhận hoàn tiền được. Vui lòng thử lại.',
      )
      setBusy(false)
    }
  }

  return (
    <Modal
      open
      title={`Hoàn tiền phiếu #${refund.id}`}
      onClose={onClose}
      footer={
        <>
          <Button variant="outline" onClick={onClose} disabled={busy}>
            Hủy
          </Button>
          <Button isLoading={busy} disabled={!file} onClick={() => void handleSubmit()}>
            Xác nhận đã hoàn tiền
          </Button>
        </>
      }
    >
      {error ? (
        <p role="alert" className="mb-4 rounded-md border border-danger/20 bg-danger-bg px-3 py-2 text-label text-danger">
          {error}
        </p>
      ) : null}

      <div className="flex flex-col gap-4">
        <div className="rounded-lg border border-border-hairline bg-surface-muted/40 p-4 text-table">
          <p className="text-badge text-text-muted">{REFUND_TYPE_LABELS[refund.refundType]}</p>
          <p className="mt-1 text-subsection tabular-nums text-primary">
            Số tiền chuyển khoản: {formatCurrency(refund.netRefundAmount)}
          </p>
          <dl className="mt-3 space-y-1 border-t border-border-hairline pt-2">
            <div className="flex justify-between gap-2">
              <dt className="text-text-muted">Khách hàng</dt>
              <dd className="text-text-main">{refund.customerName ?? '—'}</dd>
            </div>
            <div className="flex justify-between gap-2">
              <dt className="text-text-muted">Ngân hàng</dt>
              <dd className="font-medium text-text-main">{refund.bankName ?? '—'}</dd>
            </div>
            <div className="flex justify-between gap-2">
              <dt className="text-text-muted">Số tài khoản</dt>
              <dd className="font-medium text-text-main">{refund.bankAccountNo ?? '—'}</dd>
            </div>
            <div className="flex justify-between gap-2">
              <dt className="text-text-muted">Chủ tài khoản</dt>
              <dd className="font-medium text-text-main">{refund.bankAccountHolder ?? '—'}</dd>
            </div>
          </dl>
        </div>

        <div className="flex flex-col gap-2">
          <label htmlFor="refund-proof-file" className="text-label font-medium text-text-main">
            Ảnh hóa đơn chuyển tiền (JPEG/PNG, tối đa 5 MiB) *
          </label>
          <input
            id="refund-proof-file"
            type="file"
            accept="image/jpeg,image/png"
            onChange={(event) => handleFileChange(event.target.files?.[0] ?? null)}
            className="block w-full rounded-md border border-border-hairline bg-surface px-3 py-2 text-table text-text-main file:mr-3 file:rounded file:border-0 file:bg-primary file:px-3 file:py-1.5 file:text-badge file:text-on-primary"
          />
          {previewUrl ? (
            <img
              src={previewUrl}
              alt="Xem trước hóa đơn chuyển tiền"
              className="mt-1 max-h-56 w-full rounded-md border border-border-hairline bg-surface-muted object-contain"
            />
          ) : null}
        </div>

        <Input
          label="Mã giao dịch ngân hàng (không bắt buộc)"
          placeholder="Ví dụ: FT263310099123"
          value={transferReference}
          onChange={(event) => setTransferReference(event.target.value)}
        />

        <div className="flex flex-col gap-2">
          <label htmlFor="refund-complete-note" className="text-label text-text-main">
            Ghi chú chuyển khoản (không bắt buộc)
          </label>
          <textarea
            id="refund-complete-note"
            rows={2}
            value={note}
            onChange={(event) => setNote(event.target.value)}
            placeholder="Ví dụ: Đã chuyển khoản qua tài khoản cơ sở"
            className="w-full rounded-md border border-border-hairline bg-surface px-3 py-2 text-body text-text-main focus:border-primary focus:outline-none"
          />
        </div>
      </div>
    </Modal>
  )
}
