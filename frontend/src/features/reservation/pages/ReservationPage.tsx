import { useState, type ReactNode } from 'react';
import { useNavigate, useSearchParams } from 'react-router-dom';
import { Check, CheckCircle2 } from 'lucide-react';
import { ApiError } from '../../../api/client';
import { Button } from '../../../components/ui/Button';
import { EmptyState } from '../../../components/ui/EmptyState';
import { ErrorState } from '../../../components/ui/ErrorState';
import { LoadingSpinner } from '../../../components/ui/LoadingSpinner';
import { StatusLabel } from '../../../components/ui/StatusLabel';
import { cn } from '../../../lib/cn';
import { formatArea, formatCurrency, formatDate, formatDateTime, formatPriceRange } from '../../../lib/format';
import { getRentalStatusDisplay, INVOICE_STATUS_DISPLAY } from '../../../lib/statusMappings';
import { useCreateVnPayUrl } from '../../billing/hooks/usePayment';
import {
  CatalogFilters,
  type CatalogFilterValue,
} from '../../catalog/components/CatalogFilters';
import {
  useAvailability,
  useFacilities,
  useFacility,
  useFacilityUnitTypes,
  useUnitTypes,
} from '../../catalog/hooks/useCatalog';
import { buildRentalRange, isValidIsoDate, todayIso } from '../../catalog/lib/rentalRange';
import { useCreateHold } from '../../rental/hooks/useRentals';
import type { HoldResponse, PaymentOption } from '../../rental/types';
import { estimateDeposit, estimateRent } from '../lib/estimate';

const percentFormatter = new Intl.NumberFormat('vi-VN', { maximumFractionDigits: 2 });
const formatDepositPercent = (percent: number): string => `${percentFormatter.format(percent)}%`;

type Step = 1 | 2 | 3;

const STEPS: { id: Step; label: string }[] = [
  { id: 1, label: 'Thông tin thuê' },
  { id: 2, label: 'Kiểm tra chi phí' },
  { id: 3, label: 'Xác nhận' },
];

interface SummaryRowProps {
  label: string;
  children: ReactNode;
}

const SummaryRow = ({ label, children }: SummaryRowProps) => (
  <div className="flex items-start justify-between gap-4 border-b border-border-hairline py-3 last:border-b-0">
    <span className="text-table text-text-muted">{label}</span>
    <span className="text-right text-table text-text-main">{children}</span>
  </div>
);

const PAYMENT_OPTION_CHOICES: {
  id: PaymentOption;
  title: string;
  description: string;
}[] = [
    {
      id: 'FULL',
      title: 'Thanh toán tất cả',
      description: 'Thanh toán toàn bộ tiền thuê và tiền cọc ngay khi giữ chỗ.',
    },
    {
      id: 'DEPOSIT',
      title: 'Thanh toán cọc thôi',
      description:
        'Chỉ thanh toán tiền cọc để giữ chỗ; phần tiền thuê còn lại thanh toán đầy đủ khi nhận kho.',
    },
  ];

interface PaymentOptionSelectorProps {
  value: PaymentOption;
  disabled?: boolean;
  onChange: (next: PaymentOption) => void;
}

const PaymentOptionSelector = ({ value, disabled = false, onChange }: PaymentOptionSelectorProps) => (
  <fieldset className="flex flex-col gap-2.5" disabled={disabled}>
    <legend className="text-label font-medium text-text-main">Hình thức thanh toán</legend>
    <div className="grid grid-cols-1 gap-3 sm:grid-cols-2">
      {PAYMENT_OPTION_CHOICES.map((choice) => {
        const selected = value === choice.id;
        return (
          <label
            key={choice.id}
            className={cn(
              'flex cursor-pointer items-start gap-3 rounded-lg border p-4 transition-colors',
              selected
                ? 'border-primary bg-forest-tint/40'
                : 'border-border-hairline bg-surface hover:border-primary/40',
              disabled && 'cursor-not-allowed opacity-70',
            )}
          >
            <input
              type="radio"
              name="payment-option"
              value={choice.id}
              checked={selected}
              disabled={disabled}
              onChange={() => onChange(choice.id)}
              className="mt-0.5 size-4 cursor-pointer accent-primary"
            />
            <span className="flex flex-col gap-1">
              <span className="text-body-medium text-text-main">{choice.title}</span>
              <span className="text-table text-text-muted">{choice.description}</span>
            </span>
          </label>
        );
      })}
    </div>
  </fieldset>
);

export const ReservationPage = () => {
  const navigate = useNavigate();
  const [searchParams] = useSearchParams();
  const [step, setStep] = useState<Step>(1);
  const [note, setNote] = useState('');
  const [paymentOption, setPaymentOption] = useState<PaymentOption>('FULL');
  const [acceptedTerms, setAcceptedTerms] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [holdResult, setHoldResult] = useState<HoldResponse | null>(null);

  const initialStart = searchParams.get('start') ?? '';
  const initialMonths = Number(searchParams.get('months') ?? '1');

  const [filters, setFilters] = useState<CatalogFilterValue>({
    q: '',
    facilityId: searchParams.get('facilityId') ?? '',
    unitTypeId: searchParams.get('unitTypeId') ?? '',
    startDate: isValidIsoDate(initialStart) ? initialStart : todayIso(),
    months: Number.isFinite(initialMonths) && initialMonths > 0 ? initialMonths : 1,
  });

  const facilitiesQuery = useFacilities();
  const unitTypesQuery = useUnitTypes();
  const facilityUnitTypesQuery = useFacilityUnitTypes(filters.facilityId);
  const facilityQuery = useFacility(filters.facilityId);
  const range = buildRentalRange(filters.startDate, filters.months);
  const availabilityQuery = useAvailability(
    filters.facilityId ? { ...range, facilityId: filters.facilityId } : null,
  );
  const createHold = useCreateHold();
  const createVnPayUrl = useCreateVnPayUrl();

  const facility = facilityQuery.data ?? null;
  const activeUnitTypes = facilityUnitTypesQuery.data ?? unitTypesQuery.data ?? [];
  const unitType =
    activeUnitTypes.find(
      (item) => String(item.id) === String(filters.unitTypeId),
    ) ?? null;
  const availabilityRow = availabilityQuery.isSuccess
    ? (availabilityQuery.data ?? []).find(
      (row) =>
        String(row.facilityId) === String(filters.facilityId) &&
        String(row.unitTypeId) === String(filters.unitTypeId),
    )
    : undefined;
  const availableCount = availabilityQuery.isSuccess
    ? (availabilityRow?.availableCount ?? 0)
    : undefined;
  const monthlyPriceRange =
    typeof availabilityRow?.monthlyPrice === 'number'
      ? { min: availabilityRow.monthlyPrice, max: availabilityRow.monthlyPrice }
      : unitType
        ? { min: unitType.minMonthlyPrice, max: unitType.maxMonthlyPrice }
        : null;
  const estimate = monthlyPriceRange
    ? estimateRent(monthlyPriceRange.min, monthlyPriceRange.max, filters.months)
    : null;
  const depositPercent =
    typeof availabilityRow?.depositPercent === 'number'
      ? availabilityRow.depositPercent
      : (availabilityQuery.data ?? []).find((row) => typeof row.depositPercent === 'number')
        ?.depositPercent;
  const depositEstimate =
    estimate && typeof depositPercent === 'number'
      ? estimateDeposit(estimate, depositPercent)
      : null;

  const goToStep = (next: Step) => {
    setError(null);
    setStep(next);
  };

  const handleContinueFromInfo = () => {
    if (!filters.facilityId || !filters.unitTypeId) {
      setError('Vui lòng chọn cơ sở và loại kho.');
      return;
    }
    if (!isValidIsoDate(filters.startDate)) {
      setError('Ngày bắt đầu không hợp lệ.');
      return;
    }
    if (!acceptedTerms) {
      setError('Bạn cần đồng ý với điều khoản thuê kho để tiếp tục.');
      return;
    }
    goToStep(2);
  };

  const handleConfirmHold = () => {
    createHold.mutate(
      {
        facilityId: filters.facilityId,
        unitTypeId: filters.unitTypeId,
        startDate: range.startDate,
        rentalMonths: filters.months,
        note: note.trim() ? note.trim() : undefined,
        paymentOption,
      },
      {
        onSuccess: (result) => {
          setError(null);
          setHoldResult(result);
          if (result.paymentOption) {
            setPaymentOption(result.paymentOption);
          }
        },
        onError: (err) => {
          setError(
            err instanceof ApiError
              ? err.message
              : 'Không thể giữ chỗ. Vui lòng kiểm tra lại thông tin và thử lại.',
          );
        },
      },
    );
  };

  const handlePay = () => {
    if (!holdResult?.invoice) return;
    createVnPayUrl.mutate(holdResult.invoice.id, {
      onSuccess: ({ paymentUrl }) => window.location.assign(paymentUrl),
      onError: (err) => {
        setError(
          err instanceof ApiError
            ? err.message
            : 'Không tạo được liên kết thanh toán VNPay. Vui lòng thử lại.',
        );
      },
    });
  };

  if (holdResult) {
    const { rental, invoice, remainingInvoice } = holdResult;
    const activeOption: PaymentOption = holdResult.paymentOption ?? 'FULL';
    const isDepositOnly = activeOption === 'DEPOSIT';
    const rentalStatus = getRentalStatusDisplay(rental.status);
    return (
      <section className="page-container px-4 py-16 sm:px-6 lg:px-10">
        <div className="flex flex-col items-center gap-3 text-center">
          <CheckCircle2 className="size-10 text-success" aria-hidden="true" />
          <h1 className="text-page-title text-text-main">Đã giữ chỗ thành công</h1>
          <p className="max-w-lg text-body text-text-muted">
            {isDepositOnly
              ? 'Kho đã được khóa lịch cho kỳ thuê của bạn. Thanh toán tiền cọc để xác nhận giữ chỗ; phần tiền thuê còn lại sẽ thanh toán đầy đủ khi nhận kho.'
              : 'Kho đã được khóa lịch cho kỳ thuê của bạn. Hoàn tất thanh toán để hợp đồng được xác nhận.'}
          </p>
        </div>

        <div className="mx-auto mt-8 w-full max-w-2xl rounded-lg border border-border-hairline bg-surface p-5">
          <SummaryRow label="Trạng thái đơn thuê">
            <StatusLabel label={rentalStatus.label} tone={rentalStatus.tone} />
          </SummaryRow>
          {rental.unitCode ? (
            <SummaryRow label="Kho được gán">
              <strong>{rental.unitCode}</strong>
            </SummaryRow>
          ) : null}
          <SummaryRow label="Kỳ thuê">
            {formatDate(rental.startDate)} – {formatDate(rental.endDate)}
          </SummaryRow>
          {rental.holdExpiresAt ? (
            <SummaryRow label="Hết hạn giữ chỗ">
              <strong className="text-warning">{formatDateTime(rental.holdExpiresAt)}</strong>
            </SummaryRow>
          ) : null}
          <SummaryRow label="Hình thức thanh toán">
            {isDepositOnly ? 'Thanh toán cọc trước (trả phần thuê khi nhận kho)' : 'Thanh toán tất cả'}
          </SummaryRow>
          {invoice ? (
            isDepositOnly ? (
              <>
                <SummaryRow label="Hóa đơn tiền cọc">
                  <StatusLabel
                    label={INVOICE_STATUS_DISPLAY[invoice.status].label}
                    tone={INVOICE_STATUS_DISPLAY[invoice.status].tone}
                  />
                </SummaryRow>
                <SummaryRow label="Tiền cọc cần thanh toán ngay">
                  <strong className="text-body-medium">{formatCurrency(invoice.totalAmount)}</strong>
                </SummaryRow>
                {remainingInvoice ? (
                  <>
                    <SummaryRow label="Hóa đơn tiền thuê (khi nhận kho)">
                      <StatusLabel
                        label={INVOICE_STATUS_DISPLAY[remainingInvoice.status].label}
                        tone={INVOICE_STATUS_DISPLAY[remainingInvoice.status].tone}
                      />
                    </SummaryRow>
                    <SummaryRow label="Tiền thuê thanh toán khi nhận kho">
                      {formatCurrency(remainingInvoice.totalAmount)}
                    </SummaryRow>
                  </>
                ) : null}
              </>
            ) : (
              <>
                <SummaryRow label="Hóa đơn">
                  <StatusLabel
                    label={INVOICE_STATUS_DISPLAY[invoice.status].label}
                    tone={INVOICE_STATUS_DISPLAY[invoice.status].tone}
                  />
                </SummaryRow>
                {typeof invoice.rentAmount === 'number' ? (
                  <SummaryRow label="Tiền thuê">{formatCurrency(invoice.rentAmount)}</SummaryRow>
                ) : null}
                {typeof invoice.depositAmount === 'number' ? (
                  <SummaryRow label="Tiền cọc">{formatCurrency(invoice.depositAmount)}</SummaryRow>
                ) : null}
                <SummaryRow label="Tổng cần thanh toán">
                  <strong className="text-body-medium">{formatCurrency(invoice.totalAmount)}</strong>
                </SummaryRow>
              </>
            )
          ) : null}
        </div>

        {error ? (
          <p role="alert" className="mx-auto mt-4 w-full max-w-2xl rounded-md border border-danger/20 bg-danger-bg px-3 py-2 text-label text-danger">
            {error}
          </p>
        ) : null}

        <div className="mt-6 flex flex-wrap justify-center gap-3">
          {invoice && invoice.status === 'PENDING' ? (
            <Button isLoading={createVnPayUrl.isPending} onClick={handlePay}>
              {isDepositOnly ? 'Thanh toán tiền cọc qua VNPay' : 'Thanh toán ngay qua VNPay'}
            </Button>
          ) : null}
          <Button variant="outline" onClick={() => navigate('/my-rentals')}>
            Xem Kho của tôi
          </Button>
        </div>
      </section>
    );
  }

  return (
    <section className="page-container px-4 py-10 sm:px-6 lg:px-10">
      <h1 className="text-page-title text-text-main">Đặt kho</h1>
      <p className="mt-2 text-body text-text-muted">
        Hoàn tất 3 bước để giữ chỗ. Hệ thống kiểm tra lại tồn kho và gán kho cụ thể khi bạn xác
        nhận.
      </p>

      <ol className="mt-8 flex flex-wrap items-center gap-3">
        {STEPS.map((item, index) => {
          const state = item.id === step ? 'current' : item.id < step ? 'done' : 'todo';
          return (
            <li key={item.id} className="flex items-center gap-2">
              <span
                className={cn(
                  'flex size-7 items-center justify-center rounded-full text-badge font-semibold',
                  state === 'current'
                    ? 'bg-primary text-on-primary'
                    : state === 'done'
                      ? 'bg-forest-tint text-primary'
                      : 'bg-surface-muted text-text-muted',
                )}
              >
                {state === 'done' ? <Check className="size-4" aria-hidden="true" /> : item.id}
              </span>
              <span
                className={cn(
                  'text-label',
                  state === 'current' ? 'font-semibold text-text-main' : 'text-text-muted',
                )}
              >
                {item.label}
              </span>
              {index < STEPS.length - 1 ? (
                <span className="h-px w-6 bg-border-hairline" aria-hidden="true" />
              ) : null}
            </li>
          );
        })}
      </ol>

      {error ? (
        <p role="alert" className="mt-6 rounded-md border border-danger/20 bg-danger-bg px-3 py-2 text-label text-danger">
          {error}
        </p>
      ) : null}

      {step === 1 ? (
        <div className="mt-8 flex flex-col gap-6">
          {facilitiesQuery.isError || unitTypesQuery.isError ? (
            <ErrorState
              title="Không tải được dữ liệu cơ sở"
              onRetry={() => {
                facilitiesQuery.refetch();
                unitTypesQuery.refetch();
              }}
            />
          ) : facilitiesQuery.isPending || unitTypesQuery.isPending ? (
            <LoadingSpinner text="Đang tải dữ liệu cơ sở…" />
          ) : (
            <>
              <CatalogFilters
                facilities={(facilitiesQuery.data ?? []).filter(
                  (item) => item.status === 'ACTIVE',
                )}
                unitTypes={unitTypesQuery.data ?? []}
                value={filters}
                onChange={setFilters}
                onSubmit={handleContinueFromInfo}
                submitLabel="Kiểm tra chi phí"
              />

              <div className="flex flex-col gap-2">
                <label htmlFor="reservation-note" className="text-label text-text-main">
                  Ghi chú cho đơn thuê (không bắt buộc)
                </label>
                <textarea
                  id="reservation-note"
                  rows={3}
                  value={note}
                  onChange={(event) => setNote(event.target.value)}
                  placeholder="Ví dụ: cần bàn giao ngoài giờ hành chính"
                  className="w-full rounded-md border border-border-hairline bg-surface px-3 py-2.5 text-body text-text-main transition-colors placeholder:text-text-muted/60 focus:border-primary focus:outline-none focus:ring-2 focus:ring-primary/20"
                />
              </div>

              <label className="flex cursor-pointer items-start gap-2.5">
                <input
                  type="checkbox"
                  checked={acceptedTerms}
                  onChange={(event) => setAcceptedTerms(event.target.checked)}
                  className="mt-0.5 size-4 cursor-pointer accent-primary"
                />
                <span className="text-table text-text-muted">
                  Tôi đã đọc và đồng ý với điều khoản thuê kho, quy định hủy và chính sách hoàn cọc
                  hiện hành.
                </span>
              </label>
            </>
          )}
        </div>
      ) : null}

      {step === 2 && unitType ? (
        <div className="mt-8 flex flex-col gap-6">
          <div className="rounded-lg border border-border-hairline bg-surface p-5">
            <SummaryRow label="Cơ sở">
              {facility ? facility.name : filters.facilityId}
            </SummaryRow>
            <SummaryRow label="Loại kho">
              {unitType.name} · {formatArea(unitType.sizeM2)}
            </SummaryRow>
            <SummaryRow label="Kỳ thuê">
              {formatDate(range.startDate)} – {formatDate(range.endDate)} ({filters.months} tháng,
              không gồm ngày kết thúc)
            </SummaryRow>
            <SummaryRow label="Tồn kho trong kỳ">
              {availabilityQuery.isPending ? (
                'Đang kiểm tra…'
              ) : availabilityQuery.isError ? (
                <span className="text-warning">Không kiểm tra được tồn kho</span>
              ) : availableCount && availableCount > 0 ? (
                <StatusLabel label={`Còn ${availableCount} kho`} tone="success" />
              ) : (
                <StatusLabel label="Hết kho trong kỳ này" tone="neutral" />
              )}
            </SummaryRow>
            {monthlyPriceRange ? (
              <SummaryRow label="Tiền thuê hàng tháng">
                {formatPriceRange(monthlyPriceRange.min, monthlyPriceRange.max)}/tháng
              </SummaryRow>
            ) : null}
            {estimate ? (
              <SummaryRow label="Tiền thuê dự kiến">
                {formatPriceRange(estimate.minTotal, estimate.maxTotal)}
              </SummaryRow>
            ) : null}
            {estimate && (availabilityQuery.isPending || depositEstimate) ? (
              <SummaryRow label="Tiền cọc">
                {availabilityQuery.isPending ? (
                  'Đang tính…'
                ) : depositEstimate ? (
                  <>
                    {formatPriceRange(depositEstimate.minAmount, depositEstimate.maxAmount)}{' '}
                    <span className="text-text-muted">
                      ({formatDepositPercent(depositEstimate.percent)})
                    </span>
                  </>
                ) : null}
              </SummaryRow>
            ) : null}
            {estimate && depositEstimate ? (
              paymentOption === 'DEPOSIT' ? (
                <>
                  <SummaryRow label="Thanh toán ngay (tiền cọc)">
                    <strong className="text-body-medium">
                      {formatPriceRange(depositEstimate.minAmount, depositEstimate.maxAmount)}
                    </strong>
                  </SummaryRow>
                  <SummaryRow label="Thanh toán khi nhận kho (tiền thuê)">
                    {formatPriceRange(estimate.minTotal, estimate.maxTotal)}
                  </SummaryRow>
                </>
              ) : (
                <SummaryRow label="Tổng thanh toán ngay">
                  <strong className="text-body-medium">
                    {formatPriceRange(
                      estimate.minTotal + depositEstimate.minAmount,
                      estimate.maxTotal + depositEstimate.maxAmount,
                    )}
                  </strong>
                </SummaryRow>
              )
            ) : null}
          </div>

          <PaymentOptionSelector value={paymentOption} onChange={setPaymentOption} />

          <p className="text-table text-text-muted">
            Tiền cọc và tổng phải trả cuối cùng được xác nhận ngay khi giữ chỗ, theo chính sách phí
            đang áp dụng. Nếu chọn thanh toán cọc trước, phần tiền thuê còn lại phải thanh toán đầy
            đủ khi nhận kho.
          </p>

          {availableCount === 0 ? (
            <p className="rounded-md border border-warning-bg bg-warning-bg/60 px-4 py-3 text-table text-warning">
              Loại kho này có thể vừa hết trong kỳ đã chọn. Bạn vẫn có thể tiếp tục — hệ thống sẽ
              kiểm tra lại khi xác nhận.
            </p>
          ) : null}

          <div className="flex flex-wrap gap-3">
            <Button variant="outline" onClick={() => goToStep(1)}>
              Quay lại
            </Button>
            <Button onClick={() => goToStep(3)}>Tiếp tục</Button>
          </div>
        </div>
      ) : null}

      {step === 3 && unitType ? (
        <div className="mt-8 flex flex-col gap-6">
          <div className="rounded-lg border border-border-hairline bg-surface p-5">
            <SummaryRow label="Cơ sở">
              {facility ? facility.name : filters.facilityId}
            </SummaryRow>
            <SummaryRow label="Loại kho">
              {unitType.name} · {formatArea(unitType.sizeM2)}
            </SummaryRow>
            <SummaryRow label="Kỳ thuê">
              {formatDate(range.startDate)} – {formatDate(range.endDate)} ({filters.months} tháng)
            </SummaryRow>
            {note.trim() ? <SummaryRow label="Ghi chú">{note.trim()}</SummaryRow> : null}
            {monthlyPriceRange ? (
              <SummaryRow label="Tiền thuê hàng tháng">
                {formatPriceRange(monthlyPriceRange.min, monthlyPriceRange.max)}/tháng
              </SummaryRow>
            ) : null}
            {estimate ? (
              <SummaryRow label="Tiền thuê dự kiến">
                {formatPriceRange(estimate.minTotal, estimate.maxTotal)}
              </SummaryRow>
            ) : null}
            {depositEstimate ? (
              <SummaryRow label="Tiền cọc">
                {formatPriceRange(depositEstimate.minAmount, depositEstimate.maxAmount)}{' '}
                <span className="text-text-muted">
                  ({formatDepositPercent(depositEstimate.percent)})
                </span>
              </SummaryRow>
            ) : null}
            <SummaryRow label="Hình thức thanh toán">
              {paymentOption === 'DEPOSIT'
                ? 'Thanh toán cọc thôi (trả tiền thuê khi nhận kho)'
                : 'Thanh toán tất cả'}
            </SummaryRow>
            {estimate && depositEstimate ? (
              paymentOption === 'DEPOSIT' ? (
                <>
                  <SummaryRow label="Thanh toán ngay (tiền cọc)">
                    <strong className="text-body-medium">
                      {formatPriceRange(depositEstimate.minAmount, depositEstimate.maxAmount)}
                    </strong>
                  </SummaryRow>
                  <SummaryRow label="Thanh toán khi nhận kho (tiền thuê)">
                    {formatPriceRange(estimate.minTotal, estimate.maxTotal)}
                  </SummaryRow>
                </>
              ) : (
                <SummaryRow label="Tổng thanh toán ngay">
                  <strong className="text-body-medium">
                    {formatPriceRange(
                      estimate.minTotal + depositEstimate.minAmount,
                      estimate.maxTotal + depositEstimate.maxAmount,
                    )}
                  </strong>
                </SummaryRow>
              )
            ) : null}
          </div>

          <p className="text-table text-text-muted">
            {paymentOption === 'DEPOSIT'
              ? 'Khi xác nhận, hệ thống sẽ khóa lịch kho và tạo hóa đơn tiền cọc (thanh toán trước khi hết hạn giữ chỗ) cùng hóa đơn tiền thuê thanh toán khi nhận kho.'
              : 'Khi xác nhận, hệ thống sẽ khóa lịch kho, gán một kho cụ thể và tạo hóa đơn trong thời gian giữ chỗ. Bạn cần thanh toán trước khi hết hạn giữ chỗ.'}
          </p>

          <div className="flex flex-wrap gap-3">
            <Button
              variant="outline"
              onClick={() => goToStep(2)}
              disabled={createHold.isPending}
            >
              Quay lại
            </Button>
            <Button isLoading={createHold.isPending} onClick={handleConfirmHold}>
              Xác nhận giữ chỗ
            </Button>
          </div>
        </div>
      ) : null}

      {step > 1 && !unitType ? (
        <div className="mt-8">
          <EmptyState
            title="Thiếu thông tin loại kho"
            description="Vui lòng quay lại bước 1 và chọn cơ sở cùng loại kho."
            action={<Button onClick={() => goToStep(1)}>Quay lại bước 1</Button>}
          />
        </div>
      ) : null}
    </section>
  );
};
