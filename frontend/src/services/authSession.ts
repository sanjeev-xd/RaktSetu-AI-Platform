export type AppRole = 'hospital' | 'donor' | 'bank' | 'admin';

const TOKEN_KEY = 'raktsetu.accessToken';
const ROLE_KEY = 'raktsetu.role';

export function getAccessToken(): string | null {
  return typeof localStorage === 'undefined' ? null : localStorage.getItem(TOKEN_KEY);
}

export function saveAuthSession(accessToken: string, role: AppRole): void {
  if (!accessToken || accessToken === 'demo') throw new Error('The server did not return a valid access token.');
  localStorage.setItem(TOKEN_KEY, accessToken);
  localStorage.setItem(ROLE_KEY, role);
}

export function saveRole(role: AppRole): void {
  if (typeof localStorage !== 'undefined') localStorage.setItem(ROLE_KEY, role);
}

export function getStoredRole(): AppRole | null {
  if (typeof localStorage === 'undefined') return null;
  const role = localStorage.getItem(ROLE_KEY);
  return role === 'hospital' || role === 'donor' || role === 'bank' || role === 'admin' ? role : null;
}

export function clearAuthSession(): void {
  if (typeof localStorage === 'undefined') return;
  localStorage.removeItem(TOKEN_KEY);
  localStorage.removeItem(ROLE_KEY);
}
