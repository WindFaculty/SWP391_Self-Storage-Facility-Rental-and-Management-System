import { api, withQuery } from '../../../api/api'
import type {
  CompleteSettlementPayload,
  OpsRefundList,
  RefundRequest,
  RefundStatus,
  RefundType,
  SettlementPreview,
  SettlementResponse,
} from '../../billing/types'

export const getSettlementPreview = (
  rentalId: number,
  returnDate?: string,
): Promise<SettlementPreview> =>
  api.get(withQuery(`/ops/rentals/${rentalId}/settlement-preview`, { returnDate }))

export const completeReturnSettlement = (
  rentalId: number,
  payload: CompleteSettlementPayload,
): Promise<SettlementResponse> => api.post(`/ops/rentals/${rentalId}/settlement`, payload)

export const listFacilityRefunds = (filters: {
  facilityId: number
  status?: RefundStatus | null
  refundType?: RefundType | null
}): Promise<OpsRefundList> => api.get(withQuery('/ops/refunds', filters))

export const completeRefundTransfer = (
  refundId: number,
  input: { transferReference?: string; note?: string },
  proofImage: File,
): Promise<RefundRequest> => {
  const formData = new FormData()
  formData.append('data', new Blob([JSON.stringify(input)], { type: 'application/json' }))
  formData.append('proofImage', proofImage)
  return api.post(`/ops/refunds/${refundId}/complete`, formData)
}
