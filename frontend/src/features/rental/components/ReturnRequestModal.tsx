import { useState } from 'react';
import { ApiError } from '../../../api/client';
import { Button } from '../../../components/ui/Button';
import { Input } from '../../../components/ui/Input';
import { LoadingSpinner } from '../../../components/ui/LoadingSpinner';
import { Modal } from '../../../components/ui/Modal';
import { formatCurrency, formatDate } from '../../../lib/format';
import { REFUND_TYPE_LABELS } from '../../../lib/statusMappings';
import { BankAccountFields, type BankAccountDraft } from '../../billing/components/BankAccountFields';
import { isValidIsoDate } from '../../catalog/lib/rentalRange';
import { useRequestReturn, useReturnPreview } from '../hooks/useRentals';
import type { Rental } from '../types';

interface ReturnRequestModalProps {
  rental: Rental;
  onClose: () => void;
}

export const ReturnRequestModal = ({ rental, onClose }: ReturnRequestModalProps) => {
  const requestReturn = useRequestReturn();
  const [requestedDate, setRequestedDate] = useState(rental.endDate);
  const [note, setNote] = useState('');
  const [bank, setBank] = useState<BankAccountDraft>({
    bankName: '',
    bankAccountNo: '',
    bankAccountHolder: '',
  });
  const [error, setError] = useState<string | null>(null);
  const [done, setDone] = useState(false);

  const validDate = isValidIsoDate(requestedDate);
  const previewQuery = useReturnPreview(rental.id, requestedDate, validDate && !done);
  const preview = previewQuery.data;
  const requiresBankInfo = Boolean(preview?.bankInfoRequired);

  const handleSubmit = () => {
    if (!validDate) {
      setError('Ngày trả kho không hợp lệ.');
      return;
    }
    const anyBank =
      Boolean(bank.bankName.trim()) ||
      Boolean(bank.bankAccountNo.trim()) ||
      Boolean(bank.bankAccountHolder.trim());
    const fullBank =
      Boolean(bank.bankName.trim()) &&
      Boolean(bank.bankAccountNo.trim()) &&
      Boolean(bank.bankAccountHolder.trim());

    if ((requiresBankInfo || anyBank) && !fullBank) {
      setError('Vui lòng điền đầy đủ tên ngân hàng, số tài khoản và tên chủ tài khoản nhận hoàn tiền.');
      return;
    }

    setError(null);
    requestReturn.mutate(
      {
        rentalId: rental.id,
        payload: {
          requestedDate,
          note: note.trim() ? note.trim() : undefined,
          ...(fullBank
            ? {
              bankName: bank.bankName.trim(),
              bankAccountNo: bank.bankAccountNo.trim(),
              bankAccountHolder: bank.bankAccountHolder.trim(),
            }
            : {}),
        },
      },
      {
        onSuccess: () => setDone(true),
        onError: (err) => {
          setError(
            err instanceof ApiError
              ? err.message
              : 'Không thể gửi yêu cầu trả kho. Vui lòng thử lại.',
          );
        },
      },
    );
  };

  return (
    <Modal
      open
      title="Yêu cầu trả kho & Hoàn tiền"
      onClose={onClose}
      footer={
        done ? (
          <Button variant="outline" onClick={onClose}>
            Đóng
          </Button>
        ) : (
          <>
            <Button variant="outline" onClick={onClose} disabled={requestReturn.isPending}>
              Hủy
            </Button>
            <Button isLoading={requestReturn.isPending} onClick={handleSubmit}>
              Gửi yêu cầu trả kho
            </Button>
          </>
        )
      }
    >
      {error ? (
        <p role="alert" className="mb-4 rounded-md border border-danger/20 bg-danger-bg px-3 py-2 text-label text-danger">
          {error}
        </p>
      ) : null}

      {done ? (
        <div className="flex flex-col gap-3">
          <p className="text-body-medium text-text-main">Đã gửi yêu cầu trả kho thành công.</p>
          <p className="text-table text-text-muted">
            Quản lý kho sẽ kiểm tra tình trạng kho thực tế khi nhận lại kho, áp dụng các khoản phí
            hư hại (nếu có) và thực hiện chuyển khoản hoàn tiền kèm ảnh hóa đơn lên hệ thống. Bạn có
            thể theo dõi tiến độ tại mục <strong>Thanh toán &rarr; Hoàn tiền</strong>.
          </p>
        </div>
      ) : (
        <div className="flex flex-col gap-4">
          <p className="text-table text-text-muted">
            Kỳ thuê hiện tại kết thúc ngày{' '}
            <strong className="text-text-main">{formatDate(rental.endDate)}</strong>. Chọn ngày bạn
            muốn trả kho để xem dự tính tiền hoàn trả.
          </p>

          <Input
            label="Ngày trả kho mong muốn"
            type="date"
            value={requestedDate}
            onChange={(event) => setRequestedDate(event.target.value)}
          />

          {previewQuery.isPending ? (
            <div className="flex items-center gap-2 rounded-lg border border-border-hairline px-4 py-3 text-table text-text-muted">
              <LoadingSpinner size="sm" />
              <span>Đang tính dự kiến hoàn tiền theo chính sách…</span>
            </div>
          ) : preview ? (
            <div className="rounded-lg border border-border-hairline bg-surface-muted/40 p-4 text-table">
              <div className="flex items-center justify-between gap-2">
                <span className="font-medium text-text-main">
                  {REFUND_TYPE_LABELS[preview.refundType]}
                </span>
                <span className="text-badge text-text-muted">
                  Báo trước: {preview.returnNoticeDays} ngày
                </span>
              </div>

              {preview.refundType === 'EARLY_RETURN' ? (
                <p className="mt-2 rounded-md border border-warning/30 bg-warning-bg/60 px-3 py-2 text-badge text-warning">
                  Trả sớm hơn {preview.returnNoticeDays} ngày trước hạn: bạn sẽ{' '}
                  <strong>mất tiền cọc ({formatCurrency(preview.forfeitedDepositAmount)})</strong> và
                  được hoàn phần tiền thuê chưa sử dụng (sau khi trừ phí hư hại nếu có).
                </p>
              ) : (
                <p className="mt-2 rounded-md border border-border-hairline bg-surface px-3 py-2 text-badge text-text-muted">
                  {preview.refundType === 'NOTICE_WINDOW_RETURN'
                    ? `Trả trong vòng ${preview.returnNoticeDays} ngày trước ngày hết hạn: chỉ hoàn lại tiền cọc, không hoàn tiền thuê những ngày còn lại.`
                    : 'Trả đúng hạn / hết hạn: chỉ hoàn lại tiền cọc, không hoàn tiền thuê.'}
                </p>
              )}

              <dl className="mt-3 space-y-1.5 border-t border-border-hairline pt-3">
                <div className="flex justify-between gap-3">
                  <dt className="text-text-muted">Tổng tiền thuê (không tính cọc)</dt>
                  <dd className="tabular-nums text-text-main">
                    {formatCurrency(preview.totalRentAmount)}
                  </dd>
                </div>
                <div className="flex justify-between gap-3">
                  <dt className="text-text-muted">Tiền cọc đã đóng</dt>
                  <dd className="tabular-nums text-text-main">
                    {formatCurrency(preview.depositPaidAmount)}
                    {preview.forfeitedDepositAmount > 0 ? ' (mất cọc)' : ''}
                  </dd>
                </div>
                {preview.refundType === 'EARLY_RETURN' ? (
                  <>
                    <div className="flex justify-between gap-3">
                      <dt className="text-text-muted">
                        Số ngày sử dụng ({preview.usedDays}/{preview.totalDays} ngày)
                      </dt>
                      <dd className="tabular-nums text-text-main">
                        −{formatCurrency(preview.usedRentAmount)}
                      </dd>
                    </div>
                  </>
                ) : null}
                {preview.unpaidFeesAmount > 0 ? (
                  <div className="flex justify-between gap-3">
                    <dt className="text-text-muted">Phí quá hạn / phụ phí chưa thanh toán</dt>
                    <dd className="tabular-nums text-danger">
                      −{formatCurrency(preview.unpaidFeesAmount)}
                    </dd>
                  </div>
                ) : null}
                <div className="flex justify-between gap-3 border-t border-border-hairline pt-2 font-medium">
                  <dt className="text-text-main">Dự kiến hoàn (trước phí hư hại)</dt>
                  <dd className="tabular-nums text-primary">
                    {formatCurrency(preview.estimatedNetRefund)}
                  </dd>
                </div>
              </dl>
            </div>
          ) : null}

          <BankAccountFields
            value={bank}
            onChange={setBank}
            required={requiresBankInfo}
            disabled={requestReturn.isPending}
          />

          <div className="flex flex-col gap-2">
            <label htmlFor="return-note" className="text-label text-text-main">
              Ghi chú (không bắt buộc)
            </label>
            <textarea
              id="return-note"
              rows={2}
              value={note}
              onChange={(event) => setNote(event.target.value)}
              placeholder="Ví dụ: muốn trả sớm hơn ngày kết thúc hợp đồng"
              className="w-full rounded-md border border-border-hairline bg-surface px-3 py-2 text-body text-text-main transition-colors placeholder:text-text-muted/60 focus:border-primary focus:outline-none focus:ring-2 focus:ring-primary/20"
            />
          </div>
        </div>
      )}
    </Modal>
  );
};
