import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { refundApi } from '../api/refundApi';
import type { UpdatePayoutAccountPayload } from '../types';

export const useMyRefunds = () =>
  useQuery({
    queryKey: ['refunds', 'me'],
    queryFn: refundApi.listMyRefunds,
  });

export const useUpdatePayoutAccount = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({
      refundId,
      payload,
    }: {
      refundId: number;
      payload: UpdatePayoutAccountPayload;
    }) => refundApi.updatePayoutAccount(refundId, payload),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['refunds'] });
    },
  });
};
