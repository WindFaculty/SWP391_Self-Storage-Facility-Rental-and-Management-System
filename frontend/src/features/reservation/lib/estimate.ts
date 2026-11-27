export interface RentEstimate {
  minTotal: number;
  maxTotal: number;
}

export interface DepositEstimate {
  minAmount: number;
  maxAmount: number;
  percent: number;
}

export const estimateRent = (
  minMonthlyPrice: number,
  maxMonthlyPrice: number,
  months: number,
): RentEstimate => ({
  minTotal: minMonthlyPrice * months,
  maxTotal: maxMonthlyPrice * months,
});

const roundCurrency = (value: number): number => Math.round(value * 100) / 100;

export const estimateDeposit = (
  rent: RentEstimate,
  depositPercent: number,
): DepositEstimate => ({
  minAmount: roundCurrency((rent.minTotal * depositPercent) / 100),
  maxAmount: roundCurrency((rent.maxTotal * depositPercent) / 100),
  percent: depositPercent,
});
