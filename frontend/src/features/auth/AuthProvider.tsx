import { useEffect, useState, type ReactNode } from 'react';
import { apiClient } from '../../api/client';
import { queryClient } from '../../app/queryClient';
import { authApi } from './api/authApi';
import { AuthContext } from './auth-context';
import type { AuthUser, LoginRequest, RegisterRequest } from './types';

const clearClientSession = () => {
  apiClient.clearTokens();
  queryClient.clear();
  if (typeof sessionStorage !== 'undefined') {
    sessionStorage.clear();
  }
  if (typeof localStorage !== 'undefined') {
    localStorage.removeItem('storage_access_token');
    localStorage.removeItem('storage_refresh_token');
    localStorage.removeItem('storage_user');
  }
};

export const AuthProvider = ({ children }: { children: ReactNode }) => {
  const [user, setUser] = useState<AuthUser | null>(null);
  const [isLoading, setIsLoading] = useState(true);
  const [logoutError, setLogoutError] = useState('');
  useEffect(() => {
    let cancelled = false;
    const expired = () => {
      clearClientSession();
      setUser(null);
    };
    window.addEventListener('auth:expired', expired);
    void authApi.me().then(me => {
      if (!cancelled) { apiClient.setCookieSession(true); setUser(me); }
    }).catch(() => {
      if (!cancelled) { clearClientSession(); setUser(null); }
    }).finally(() => { if (!cancelled) setIsLoading(false); });
    return () => { cancelled = true; window.removeEventListener('auth:expired', expired); };
  }, []);
  const acceptSession = async (): Promise<AuthUser> => {
    apiClient.setCookieSession(true);
    const me = await authApi.me();
    setUser(me);
    return me;
  };
  const login = async (payload: LoginRequest): Promise<AuthUser> => {
    await authApi.cookieLogin(payload);
    return acceptSession();
  };
  const register = async (payload: RegisterRequest): Promise<AuthUser> => {
    await authApi.cookieRegister(payload);
    return acceptSession();
  };
  const logout = async (): Promise<boolean> => {
    setLogoutError('');
    try {
      await authApi.logout();
      clearClientSession();
      setUser(null);
      return true;
    } catch {
      setLogoutError('Không thể đăng xuất. Vui lòng thử lại.');
      return false;
    }
  };
  return <AuthContext.Provider value={{ user, isAuthenticated: Boolean(user), isLoading,
    login, register, logout }}>
    {logoutError && <p role="alert" className="fixed bottom-4 right-4 z-50 rounded-md bg-surface p-4 text-danger shadow-raised">{logoutError}</p>}
    {children}
  </AuthContext.Provider>;
};
