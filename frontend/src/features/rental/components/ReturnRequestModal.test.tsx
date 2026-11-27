import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { fireEvent, render, screen } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { ReturnRequestModal } from './ReturnRequestModal';

const rental = {
  id: 100,
  status: 'ACTIVE' as const,
  facilityId: 1,
  facilityName: 'Cơ sở Nam Sài Gòn',
  unitTypeId: 2,
  unitTypeName: 'Kho M',
  unitCode: 'A-01',
  startDate: '2026-11-01',
  endDate: '2026-12-01',
  monthlyPrice: 3000000,
};

const renderModal = () => {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(
    <QueryClientProvider client={client}>
      <ReturnRequestModal rental={rental} onClose={vi.fn()} />
    </QueryClientProvider>,
  );
};

describe('ReturnRequestModal', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('shows early return forfeiture preview and validates bank account fields before submit', async () => {
    const fetchMock = vi.fn().mockImplementation((input: unknown) => {
      const url = String(input);
      if (url.includes('/return-preview')) {
        return Promise.resolve({
          ok: true,
          status: 200,
          json: () =>
            Promise.resolve({
              data: {
                rentalId: 100,
                refundType: 'EARLY_RETURN',
                returnNoticeDays: 7,
                daysRemaining: 20,
                startDate: '2026-11-01',
                endDate: '2026-12-01',
                effectiveReturnDate: '2026-11-11',
                totalDays: 30,
                usedDays: 10,
                totalRentAmount: 3000000,
                rentPaidAmount: 3000000,
                depositPaidAmount: 450000,
                usedRentAmount: 1000000,
                forfeitedDepositAmount: 450000,
                estimatedGrossRefund: 2000000,
                unpaidFeesAmount: 0,
                estimatedNetRefund: 2000000,
                bankInfoRequired: true,
                unpaidInvoices: [],
              },
            }),
        });
      }
      return Promise.resolve({ ok: true, status: 200, json: () => Promise.resolve({ data: {} }) });
    });
    vi.stubGlobal('fetch', fetchMock);

    renderModal();

    expect(await screen.findByText('Trả kho sớm (mất cọc)')).toBeInTheDocument();
    expect(screen.getByText(/mất tiền cọc/)).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: 'Gửi yêu cầu trả kho' }));
    expect(
      await screen.findByText(
        'Vui lòng điền đầy đủ tên ngân hàng, số tài khoản và tên chủ tài khoản nhận hoàn tiền.',
      ),
    ).toBeInTheDocument();

    fireEvent.change(screen.getByLabelText('Tên ngân hàng'), { target: { value: 'Vietcombank' } });
    fireEvent.change(screen.getByLabelText('Số tài khoản'), { target: { value: '0123456789' } });
    fireEvent.change(screen.getByLabelText('Tên chủ tài khoản'), { target: { value: 'Nguyen Van A' } });

    fireEvent.click(screen.getByRole('button', { name: 'Gửi yêu cầu trả kho' }));
    expect(await screen.findByText('Đã gửi yêu cầu trả kho thành công.')).toBeInTheDocument();
  });
});
