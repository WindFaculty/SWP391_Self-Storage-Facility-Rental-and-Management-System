// @vitest-environment jsdom
import { QueryClient, QueryClientProvider } from '@tanstack/react-query'
import { fireEvent, render, screen } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { FacilityRefundsPage } from './FacilityRefundsPage'

vi.mock('../../../app/providers/useSession', () => ({
  useSession: () => ({
    activeFacilityId: 1,
    facilitiesInScope: [{ id: 1, name: 'Cơ sở Nam Sài Gòn', code: 'NSG', address: 'Q7', status: 'ACTIVE' }],
    user: { id: 9, email: 'fm@example.local', fullName: 'Quản lý', role: 'FACILITY_MANAGER', facilityId: 1 },
  }),
}))

const renderPage = () => {
  const client = new QueryClient({ defaultOptions: { queries: { retry: false } } })
  return render(
    <QueryClientProvider client={client}>
      <MemoryRouter>
        <FacilityRefundsPage />
      </MemoryRouter>
    </QueryClientProvider>,
  )
}

describe('FacilityRefundsPage', () => {
  afterEach(() => {
    vi.unstubAllGlobals()
  })

  it('lists pending refunds and requires proof image upload to complete transfer', async () => {
    vi.stubGlobal(
      'fetch',
      vi.fn().mockImplementation((input: unknown) => {
        const url = String(input)
        if (url.includes('/ops/refunds?')) {
          return Promise.resolve({
            ok: true,
            status: 200,
            json: () =>
              Promise.resolve({
                data: {
                  items: [
                    {
                      id: 77,
                      facilityId: 1,
                      facilityName: 'Cơ sở Nam Sài Gòn',
                      rentalId: 100,
                      unitCode: 'A-01',
                      customerName: 'Nguyễn Văn A',
                      customerPhone: '0909123456',
                      refundType: 'EARLY_RETURN',
                      status: 'PENDING_TRANSFER',
                      totalRentAmount: 3000000,
                      depositAmount: 450000,
                      totalDays: 30,
                      usedDays: 10,
                      usedRentAmount: 1000000,
                      forfeitedDepositAmount: 450000,
                      grossRefundAmount: 2000000,
                      deductionAmount: 500000,
                      netRefundAmount: 1500000,
                      bankName: 'Vietcombank',
                      bankAccountNo: '0123456789',
                      bankAccountHolder: 'NGUYEN VAN A',
                      createdAt: '2026-11-11T09:00:00Z',
                      deductions: [{ id: 1, description: 'Thay khóa kho', amount: 500000 }],
                    },
                  ],
                  awaitingBankInfoCount: 0,
                  pendingTransferCount: 1,
                  completedCount: 0,
                },
              }),
          })
        }
        return Promise.resolve({
          ok: true,
          status: 200,
          json: () =>
            Promise.resolve({
              data: { items: [], summary: { total: 0, byStatus: {}, byTab: {} } },
            }),
        })
      }),
    )

    renderPage()

    expect(await screen.findByText(/Phiếu #77/)).toBeInTheDocument()
    expect(screen.getByText(/Vietcombank · 0123456789/)).toBeInTheDocument()

    fireEvent.click(screen.getByRole('button', { name: 'Upload hóa đơn & Hoàn tiền' }))
    expect(await screen.findByText('Hoàn tiền phiếu #77')).toBeInTheDocument()

    const confirmBtn = screen.getByRole('button', { name: 'Xác nhận đã hoàn tiền' })
    expect(confirmBtn).toBeDisabled()
  })
})
