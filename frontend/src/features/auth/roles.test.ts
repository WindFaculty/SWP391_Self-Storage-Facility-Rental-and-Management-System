import { describe, expect, it } from 'vitest';
import { getDefaultRouteForRole, resolvePostAuthRoute } from './roles';

describe('auth role routing helpers', () => {
  it('returns expected default routes for each role', () => {
    expect(getDefaultRouteForRole('CUSTOMER')).toBe('/');
    expect(getDefaultRouteForRole('FACILITY_STAFF')).toBe('/staff/operations');
    expect(getDefaultRouteForRole('FACILITY_MANAGER')).toBe('/facility/dashboard');
    expect(getDefaultRouteForRole('BUSINESS_MANAGER')).toBe('/operations/facilities');
    expect(getDefaultRouteForRole('ADMIN')).toBe('/admin/dashboard');
  });

  it('preserves pathname and query string when redirecting back after login', () => {
    expect(
      resolvePostAuthRoute('CUSTOMER', {
        from: { pathname: '/reservation/new', search: '?facilityId=1&unitTypeId=2' },
      }),
    ).toBe('/reservation/new?facilityId=1&unitTypeId=2');
  });

  it('falls back to customer home if customer came from a workspace path or auth route', () => {
    expect(
      resolvePostAuthRoute('CUSTOMER', { from: { pathname: '/facility/dashboard' } }),
    ).toBe('/');
    expect(resolvePostAuthRoute('CUSTOMER', { from: { pathname: '/auth' } })).toBe('/');
    expect(resolvePostAuthRoute('ADMIN', { from: { pathname: '/forbidden' } })).toBe(
      '/admin/dashboard',
    );
  });

  it('redirects each workspace role to its own default route when coming from another role path', () => {
    expect(
      resolvePostAuthRoute('ADMIN', { from: { pathname: '/facility/dashboard' } }),
    ).toBe('/admin/dashboard');
    expect(
      resolvePostAuthRoute('BUSINESS_MANAGER', { from: { pathname: '/admin/security' } }),
    ).toBe('/operations/facilities');
    expect(
      resolvePostAuthRoute('FACILITY_MANAGER', { from: { pathname: '/operations/reports' } }),
    ).toBe('/facility/dashboard');
    expect(
      resolvePostAuthRoute('FACILITY_STAFF', { from: { pathname: '/facility/units' } }),
    ).toBe('/staff/operations');
    expect(
      resolvePostAuthRoute('ADMIN', { from: { pathname: '/my-rentals' } }),
    ).toBe('/admin/dashboard');
  });

  it('preserves allowed workspace deep-links for matching roles', () => {
    expect(
      resolvePostAuthRoute('FACILITY_MANAGER', { from: { pathname: '/facility/units', search: '?status=AVAILABLE' } }),
    ).toBe('/facility/units?status=AVAILABLE');
    expect(
      resolvePostAuthRoute('ADMIN', { from: { pathname: '/admin/security' } }),
    ).toBe('/admin/security');
  });
});
