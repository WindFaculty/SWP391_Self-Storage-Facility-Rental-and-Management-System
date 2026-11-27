import { api, withQuery } from '../../../api/api'
import type { ReturnPreview } from '../../billing/types'
import type {
  EntityId,
  HoldRequest,
  HoldResponse,
  PaymentOption,
  RenewalRequest,
  RenewalResponse,
  Rental,
  ReturnRequestPayload,
  ReturnResponse,
} from '../types'

export const rentalApi = {
  createHold: (payload: HoldRequest): Promise<HoldResponse> => api.post('/rentals/holds', payload),

  updatePaymentOption: (rentalId: EntityId, paymentOption: PaymentOption): Promise<HoldResponse> =>
    api.post(`/rentals/${rentalId}/payment-option`, { paymentOption }),

  listMyRentals: (): Promise<Rental[]> => api.get('/rentals/me'),

  cancelRental: (rentalId: EntityId): Promise<Rental> =>
    api.post(`/rentals/${rentalId}/cancel`),

  renewRental: (rentalId: EntityId, payload: RenewalRequest): Promise<RenewalResponse> =>
    api.post(`/rentals/${rentalId}/renewals`, payload),

  previewReturn: (rentalId: EntityId, requestedDate?: string): Promise<ReturnPreview> =>
    api.get(withQuery(`/rentals/${rentalId}/return-preview`, { requestedDate })),

  requestReturn: (rentalId: EntityId, payload: ReturnRequestPayload): Promise<ReturnResponse> =>
    api.post(`/rentals/${rentalId}/return-requests`, payload),
}
