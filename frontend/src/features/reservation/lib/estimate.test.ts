import { describe, expect, it } from 'vitest';
import { estimateDeposit, estimateRent } from './estimate';

describe('estimateRent', () => {
  it('multiplies monthly price range by rental months', () => {
    expect(estimateRent(1250000, 1500000, 3)).toEqual({
      minTotal: 3750000,
      maxTotal: 4500000,
    });
  });

  it('keeps a single value when min equals max', () => {
    expect(estimateRent(650000, 650000, 1)).toEqual({ minTotal: 650000, maxTotal: 650000 });
  });
});

describe('estimateDeposit', () => {
  it('calculates deposit amount from single rent estimate and percent', () => {
    expect(estimateDeposit({ minTotal: 2500000, maxTotal: 2500000 }, 15)).toEqual({
      minAmount: 375000,
      maxAmount: 375000,
      percent: 15,
    });
  });

  it('calculates deposit range and handles decimal percentages without float drift', () => {
    expect(estimateDeposit({ minTotal: 2000000, maxTotal: 3000000 }, 12.5)).toEqual({
      minAmount: 250000,
      maxAmount: 375000,
      percent: 12.5,
    });
  });
});
