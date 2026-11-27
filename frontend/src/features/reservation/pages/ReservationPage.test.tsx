import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { fireEvent, render, screen } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { ReservationPage } from './ReservationPage';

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

const renderPage = (initialEntry: string) => {
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false } } });
  return render(
    <QueryClientProvider client={queryClient}>
      <MemoryRouter initialEntries={[initialEntry]}>
        <ReservationPage />
      </MemoryRouter>
    </QueryClientProvider>,
  );
};

describe('ReservationPage', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
  });

  it('displays deposit amount and percent in step 2 and step 3 from facility availability', async () => {
    stubApi({
      '/facilities/2/unit-types': [
        {
          id: 3,
          name: 'Kho lớn (20 m²)',
          sizeM2: 20,
          description: null,
          minMonthlyPrice: 2500000,
          maxMonthlyPrice: 2500000,
        },
      ],
      '/facilities/2': {
        id: 2,
        name: 'Kho tự quản Cầu Giấy',
        address: '68 Đường Cầu Giấy',
        phone: null,
        description: null,
        status: 'ACTIVE',
      },
      '/facilities': [
        {
          id: 2,
          name: 'Kho tự quản Cầu Giấy',
          address: '68 Đường Cầu Giấy',
          phone: null,
          description: null,
          status: 'ACTIVE',
        },
      ],
      '/unit-types': [
        {
          id: 3,
          name: 'Kho lớn (20 m²)',
          sizeM2: 20,
          description: null,
          minMonthlyPrice: 2000000,
          maxMonthlyPrice: 3000000,
        },
      ],
      '/availability': [
        {
          facilityId: 2,
          unitTypeId: 3,
          availableCount: 2,
          totalCount: 2,
          monthlyPrice: 2500000,
          depositPercent: 15,
        },
      ],
    });

    renderPage('/reserve?facilityId=2&unitTypeId=3&start=2026-11-27&months=1');

    const termsCheckbox = await screen.findByRole('checkbox');
    fireEvent.click(termsCheckbox);
    fireEvent.click(screen.getByRole('button', { name: 'Kiểm tra chi phí' }));

    expect(await screen.findByText('Tiền thuê hàng tháng')).toBeInTheDocument();
    expect(screen.getByText('2.500.000 ₫/tháng')).toBeInTheDocument();
    expect(screen.getByText('Tiền thuê dự kiến')).toBeInTheDocument();
    expect(screen.getByText('2.500.000 ₫')).toBeInTheDocument();
    expect(screen.getByText('Tiền cọc')).toBeInTheDocument();
    expect(screen.getByText(/375\.000/)).toBeInTheDocument();
    expect(screen.getByText('(15%)')).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: 'Tiếp tục' }));
    expect(screen.getByText('Tiền cọc')).toBeInTheDocument();
    expect(screen.getByText(/375\.000/)).toBeInTheDocument();
    expect(screen.getByText('(15%)')).toBeInTheDocument();
  });

  it('supports choosing deposit-only payment, switching payment option, and paying deposit on confirmation', async () => {
    const fetchMock = vi.fn().mockImplementation((input: unknown, init?: RequestInit) => {
      const url = String(input);
      if (url.includes('/rentals/holds') && init?.method === 'POST') {
        const body = JSON.parse(String(init.body));
        expect(body.paymentOption).toBe('DEPOSIT');
        return Promise.resolve(
          jsonResponse({
            data: {
              paymentOption: 'DEPOSIT',
              rental: {
                id: 99,
                status: 'PENDING_PAYMENT',
                facilityId: 2,
                unitTypeId: 3,
                unitCode: 'CG-A01',
                startDate: '2026-11-27',
                endDate: '2026-12-27',
                monthlyPrice: 2500000,
                holdExpiresAt: '2026-11-27T09:15:00Z',
                invoiceId: 501,
              },
              invoice: {
                id: '501',
                type: 'DEPOSIT',
                status: 'PENDING',
                rentAmount: 0,
                depositAmount: 375000,
                totalAmount: 375000,
                dueAt: '2026-11-27T09:15:00Z',
              },
              remainingInvoice: {
                id: '502',
                type: 'RENTAL',
                status: 'PENDING',
                rentAmount: 2500000,
                depositAmount: 0,
                totalAmount: 2500000,
                dueAt: '2026-11-28T00:00:00Z',
              },
            },
          }),
        );
      }
      if (url.includes('/rentals/99/payment-option') && init?.method === 'POST') {
        return Promise.resolve(
          jsonResponse({
            data: {
              paymentOption: 'FULL',
              rental: {
                id: 99,
                status: 'PENDING_PAYMENT',
                facilityId: 2,
                unitTypeId: 3,
                unitCode: 'CG-A01',
                startDate: '2026-11-27',
                endDate: '2026-12-27',
                monthlyPrice: 2500000,
                holdExpiresAt: '2026-11-27T09:15:00Z',
                invoiceId: 503,
              },
              invoice: {
                id: '503',
                type: 'RENTAL',
                status: 'PENDING',
                rentAmount: 2500000,
                depositAmount: 375000,
                totalAmount: 2875000,
                dueAt: '2026-11-27T09:15:00Z',
              },
              remainingInvoice: null,
            },
          }),
        );
      }
      const routes: Record<string, unknown> = {
        '/facilities/2/unit-types': [
          {
            id: 3,
            name: 'Kho lớn (20 m²)',
            sizeM2: 20,
            description: null,
            minMonthlyPrice: 2500000,
            maxMonthlyPrice: 2500000,
          },
        ],
        '/facilities/2': {
          id: 2,
          name: 'Kho tự quản Cầu Giấy',
          address: '68 Đường Cầu Giấy',
          phone: null,
          description: null,
          status: 'ACTIVE',
        },
        '/facilities': [
          {
            id: 2,
            name: 'Kho tự quản Cầu Giấy',
            address: '68 Đường Cầu Giấy',
            phone: null,
            description: null,
            status: 'ACTIVE',
          },
        ],
        '/unit-types': [
          {
            id: 3,
            name: 'Kho lớn (20 m²)',
            sizeM2: 20,
            description: null,
            minMonthlyPrice: 2000000,
            maxMonthlyPrice: 3000000,
          },
        ],
        '/availability': [
          {
            facilityId: 2,
            unitTypeId: 3,
            availableCount: 2,
            totalCount: 2,
            monthlyPrice: 2500000,
            depositPercent: 15,
          },
        ],
      };
      const key = Object.keys(routes).find((route) => url.includes(route));
      return Promise.resolve(jsonResponse({ data: key ? routes[key] : [] }));
    });
    vi.stubGlobal('fetch', fetchMock);

    renderPage('/reserve?facilityId=2&unitTypeId=3&start=2026-11-27&months=1');

    fireEvent.click(await screen.findByRole('checkbox'));
    fireEvent.click(screen.getByRole('button', { name: 'Kiểm tra chi phí' }));
    await screen.findByText('Hình thức thanh toán');

    fireEvent.click(screen.getByRole('radio', { name: /Thanh toán cọc thôi/ }));
    expect(screen.getByText('Thanh toán ngay (tiền cọc)')).toBeInTheDocument();
    expect(screen.getByText('Thanh toán khi nhận kho (tiền thuê)')).toBeInTheDocument();

    fireEvent.click(screen.getByRole('button', { name: 'Tiếp tục' }));
    expect(screen.queryByRole('radio', { name: /Thanh toán cọc thôi/ })).not.toBeInTheDocument();
    fireEvent.click(screen.getByRole('button', { name: 'Xác nhận giữ chỗ' }));

    expect(await screen.findByText('Đã giữ chỗ thành công')).toBeInTheDocument();
    expect(screen.getByText('Tiền cọc cần thanh toán ngay')).toBeInTheDocument();
    expect(screen.getByText('Tiền thuê thanh toán khi nhận kho')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Thanh toán tiền cọc qua VNPay' })).toBeInTheDocument();
    expect(screen.queryByRole('radio', { name: /Thanh toán tất cả/ })).not.toBeInTheDocument();
  });
});
