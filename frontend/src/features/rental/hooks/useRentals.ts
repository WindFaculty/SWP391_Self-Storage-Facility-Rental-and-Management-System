import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { rentalApi } from '../api/rentalApi';
import type { EntityId, HoldRequest, PaymentOption, RenewalRequest, ReturnRequestPayload } from '../types';

export const useMyRentals = () =>
  useQuery({
    queryKey: ['rentals', 'me'],
    queryFn: rentalApi.listMyRentals,
  });

export const useCreateHold = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (payload: HoldRequest) => rentalApi.createHold(payload),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['rentals'] });
      queryClient.invalidateQueries({ queryKey: ['invoices'] });
    },
  });
};

export const useUpdatePaymentOption = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ rentalId, paymentOption }: { rentalId: EntityId; paymentOption: PaymentOption }) =>
      rentalApi.updatePaymentOption(rentalId, paymentOption),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['rentals'] });
      queryClient.invalidateQueries({ queryKey: ['invoices'] });
    },
  });
};

export const useCancelRental = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (rentalId: EntityId) => rentalApi.cancelRental(rentalId),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['rentals'] });
      queryClient.invalidateQueries({ queryKey: ['refunds'] });
    },
  });
};

export const useReturnPreview = (rentalId: EntityId, requestedDate?: string, enabled = true) =>
  useQuery({
    queryKey: ['rentals', 'return-preview', rentalId, requestedDate ?? ''],
    queryFn: () => rentalApi.previewReturn(rentalId, requestedDate),
    enabled: Boolean(rentalId) && enabled,
  });

export const useRenewRental = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ rentalId, payload }: { rentalId: EntityId; payload: RenewalRequest }) =>
      rentalApi.renewRental(rentalId, payload),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['rentals'] });
      queryClient.invalidateQueries({ queryKey: ['invoices'] });
    },
  });
};

export const useRequestReturn = () => {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ rentalId, payload }: { rentalId: EntityId; payload: ReturnRequestPayload }) =>
      rentalApi.requestReturn(rentalId, payload),
    onSuccess: () => {
      queryClient.invalidateQueries({ queryKey: ['rentals'] });
    },
  });
};
