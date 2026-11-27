import type { UserRole } from './types';

export interface AuthLocationState {
  from?: { pathname?: string; search?: string };
}

const WORKSPACE_PREFIXES = ['/facility/', '/staff/', '/operations/', '/admin/'];

export const getDefaultRouteForRole = (role: UserRole): string => {
  switch (role) {
    case 'ADMIN':
      return '/admin/dashboard';
    case 'BUSINESS_MANAGER':
      return '/operations/facilities';
    case 'FACILITY_MANAGER':
      return '/facility/dashboard';
    case 'FACILITY_STAFF':
      return '/staff/operations';
    default:
      return '/';
  }
};

export const canRoleAccessPath = (role: UserRole, pathname: string): boolean => {
  const isWorkspacePath = WORKSPACE_PREFIXES.some((prefix) => pathname.startsWith(prefix));
  switch (role) {
    case 'ADMIN':
      return pathname.startsWith('/admin/') || pathname === '/operations/facilities';
    case 'BUSINESS_MANAGER':
      return pathname.startsWith('/operations/');
    case 'FACILITY_MANAGER':
      return pathname.startsWith('/facility/') || pathname.startsWith('/staff/');
    case 'FACILITY_STAFF':
      return pathname.startsWith('/staff/');
    case 'CUSTOMER':
    default:
      return !isWorkspacePath;
  }
};

export const resolvePostAuthRoute = (role: UserRole, state: unknown): string => {
  const from = (state as AuthLocationState | null)?.from;
  const pathname = from?.pathname;
  if (!pathname || pathname === '/auth' || pathname === '/forbidden') {
    return getDefaultRouteForRole(role);
  }
  if (!canRoleAccessPath(role, pathname)) {
    return getDefaultRouteForRole(role);
  }
  return `${pathname}${from?.search ?? ''}`;
};
