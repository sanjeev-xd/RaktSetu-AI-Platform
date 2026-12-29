import { api, USE_MOCKS, delay } from './api';
import { clearAuthSession, saveAuthSession, saveRole, type AppRole } from './authSession';

type BackendRole = 'DONOR' | 'HOSPITAL' | 'BLOOD_BANK' | 'ADMIN';
type LoginResponse = {
  status: string;
  message: string;
  accessToken: string;
  tokenType: string;
  expiresIn: number;
  role: BackendRole;
  email: string;
  name: string;
  verified: boolean;
};

function appRole(role: BackendRole): AppRole {
  const roles: Record<BackendRole, AppRole> = {
    DONOR: 'donor', HOSPITAL: 'hospital', BLOOD_BANK: 'bank', ADMIN: 'admin',
  };
  return roles[role];
}

export const authService = {
  async account() {
    return (await api.get<{name: string; email: string; phone: string}>('/auth/me')).data;
  },
  async login(email: string, password: string) {
    if (USE_MOCKS) {
      const role = (/admin/i.test(email) ? 'admin' : /bank/i.test(email) ? 'bank' : /donor/i.test(email) ? 'donor' : 'hospital') as AppRole;
      saveRole(role);
      return { accessToken: 'demo', role, email };
    }

    clearAuthSession();
    const response = (await api.post<LoginResponse>('/auth/login', { email, password })).data;
    if (!response.accessToken || !response.role) throw new Error('The API login response did not contain an access token and role.');
    const role = appRole(response.role);
    saveAuthSession(response.accessToken, role);
    return { ...response, role };
  },

  async register(body: { name: string; email: string; phone: string; password: string; role: AppRole },
                 verification?: { code: string; accepted: boolean; privacyAccepted: boolean; noticeVersion: string }) {
    if (USE_MOCKS) return delay({ ...body, role: body.role });
    const backendRole: Record<AppRole, BackendRole> = {
      donor: 'DONOR', hospital: 'HOSPITAL', bank: 'BLOOD_BANK', admin: 'ADMIN',
    };
    const account = { ...body, role: backendRole[body.role] };
    return (await api.post('/auth/register', verification ? { ...verification, account } : account)).data;
  },

  logout() {
    clearAuthSession();
  },
};
