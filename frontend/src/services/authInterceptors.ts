import axios, { type AxiosInstance } from 'axios';
import { clearAuthSession, getAccessToken } from './authSession.ts';

export function attachAuthInterceptors(client: AxiosInstance, onUnauthorized: () => void = () => undefined): void {
  const isCredentialSubmission = (url = '') => url.includes('/auth/login')
    || url.includes('/auth/register') || url.includes('/auth/account-recovery/');
  client.interceptors.request.use((config) => {
    const token = getAccessToken();
    if (token && !isCredentialSubmission(config.url)) config.headers.Authorization = `Bearer ${token}`;
    return config;
  });

  client.interceptors.response.use((response) => {
    const authorization = response.config.headers.Authorization;
    const activeToken = getAccessToken();
    if (typeof authorization === 'string' && authorization.startsWith('Bearer ')
        && authorization !== 'Bearer ' + activeToken) {
      throw new axios.CanceledError('The authenticated session changed.');
    }
    return response;
  }, (error: unknown) => {
    if (axios.isAxiosError(error) && error.response?.status === 401) {
      const url = error.config?.url ?? '';
      const activeToken = getAccessToken();
      if (!isCredentialSubmission(url) && activeToken && error.config?.headers.Authorization === `Bearer ${activeToken}`) {
        clearAuthSession();
        onUnauthorized();
      }
    }
    return Promise.reject(error);
  });
}
