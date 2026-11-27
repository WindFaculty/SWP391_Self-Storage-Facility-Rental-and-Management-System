import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { fireEvent, render, screen } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { MyRentalsPage } from './MyRentalsPage';

const jsonResponse = (body: unknown) => ({
  ok: true,
  status: 200,
  json: () => Promise.resolve(body),
});

const stubApi = (routes: Record<string, unknown>) => {
  vi.stubGlobal(
    'fetch',
    vi.fn().mockImplementation((input: unknown) => {
      const url = String(input);
      const key = Object.keys(routes).find((route) => url.includes(route));
      return Promise.resolve(jsonResponse({ data: key ? routes[key] : [] }));
    }),
  );
};

const renderPage = () => {
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(
    <QueryClientProvider client={queryClient}>
      <MemoryRouter>
        <MyRentalsPage />
      </MemoryRouter>
    </QueryClientProvider>,
  );
};

const pendingRental = {
  id: 'r1',
  status: 'PENDING_PAYMENT',
  facilityId: 'f1',
  facilityName: 'Cơ sở Cầu Giấy',
  unitTypeId: 't1',
  unitTypeName: 'Kho Tiêu Chuẩn',
  startDate: '2026-11-01',
  endDate: '2026-12-01',
  monthlyPrice: 1250000,
  invoiceId: 'inv1',
  holdExpiresAt: '2026-10-10T10:00:00Z',
};

describe('MyRentalsPage', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('shows the empty state when there are no pending rentals', async () => {
    stubApi({});
    renderPage();

    expect(
      await screen.findByText('Bạn không có đơn giữ chỗ nào đang chờ thanh toán.'),
    ).toBeInTheDocument();
  });

  it('shows payment and expiry for a pending rental', async () => {
    stubApi({ '/rentals/me': [pendingRental] });
    renderPage();

    expect(await screen.findByText('Cơ sở Cầu Giấy')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Thanh toán' })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Hủy giữ chỗ' })).toBeInTheDocument();
    expect(screen.getByText(/Hết hạn giữ chỗ lúc/)).toBeInTheDocument();
  });

  it('renders expired holds in the history tab without crashing', async () => {
    stubApi({
      '/rentals/me': [{ ...pendingRental, id: 'r-exp', status: 'EXPIRED' }],
    });
    renderPage();

    await screen.findByText('Bạn không có đơn giữ chỗ nào đang chờ thanh toán.');
    fireEvent.click(screen.getByRole('button', { name: 'Lịch sử' }));

    expect(await screen.findByText('Cơ sở Cầu Giấy')).toBeInTheDocument();
    expect(screen.getByText('Hết hạn giữ chỗ')).toBeInTheDocument();
  });

  it('splits reserved, active/overdue, and return-requested rentals into separate tabs', async () => {
    stubApi({
      '/rentals/me': [
        { ...pendingRental, id: 'r-res', status: 'RESERVED', facilityName: 'Kho Chờ Nhận' },
        { ...pendingRental, id: 'r-act', status: 'ACTIVE', facilityName: 'Kho Đang Thuê' },
        { ...pendingRental, id: 'r-ovd', status: 'OVERDUE', facilityName: 'Kho Quá Hạn' },
        { ...pendingRental, id: 'r-ret', status: 'RETURN_REQUESTED', facilityName: 'Kho Yêu Cầu Trả' },
      ],
    });
    renderPage();

    await screen.findByText('Bạn không có đơn giữ chỗ nào đang chờ thanh toán.');

    fireEvent.click(screen.getByRole('button', { name: 'Chờ nhận kho' }));
    expect(screen.getByText('Kho Chờ Nhận')).toBeInTheDocument();
    expect(screen.queryByText('Kho Đang Thuê')).not.toBeInTheDocument();
    expect(screen.queryByText('Kho Yêu Cầu Trả')).not.toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: 'Đang thuê' }));
    expect(screen.getByText('Kho Đang Thuê')).toBeInTheDocument();
    expect(screen.getByText('Kho Quá Hạn')).toBeInTheDocument();
    expect(screen.queryByText('Kho Chờ Nhận')).not.toBeInTheDocument();
    expect(screen.queryByText('Kho Yêu Cầu Trả')).not.toBeInTheDocument();

    fireEvent.click(screen.getAllByRole('button', { name: 'Yêu cầu trả kho' })[0]);
    expect(screen.getByText('Kho Yêu Cầu Trả')).toBeInTheDocument();
    expect(screen.queryByText('Kho Chờ Nhận')).not.toBeInTheDocument();
    expect(screen.queryByText('Kho Đang Thuê')).not.toBeInTheDocument();
  });
});
