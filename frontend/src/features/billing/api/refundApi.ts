import { api } from '../../../api/api';
import type { RefundRequest, UpdatePayoutAccountPayload } from '../types';

export const refundApi = {
  listMyRefunds: (): Promise<RefundRequest[]> => api.get('/refunds/me'),

  updatePayoutAccount: (
    refundId: number,
    payload: UpdatePayoutAccountPayload,
  ): Promise<RefundRequest> => api.patch(`/refunds/${refundId}/payout-account`, payload),
};
