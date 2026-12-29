export type AppRole = 'hospital' | 'donor' | 'bank' | 'admin';

const TOKEN_KEY = 'raktsetu.accessToken';
const ROLE_KEY = 'raktsetu.role';

// Pilot sessions end on reload. Never read a token left by an earlier deployment.
export function memorySession() {
  const values = new Map<string, string>();
  return {
    getItem: (key: string) => values.get(key) ?? null,
    setItem: (key: string, value: string) => { values.set(key, value); },
    removeItem: (key: string) => { values.delete(key); },
  };
}
const pilotStorage = import.meta.env?.MODE === 'pilot' ? memorySession() : undefined;
function storage() {
  return pilotStorage ?? (typeof localStorage === 'undefined' ? undefined : localStorage);
}

export function getAccessToken(): string | null {
  return storage()?.getItem(TOKEN_KEY) ?? null;
}

export function saveAuthSession(accessToken: string, role: AppRole): void {
  if (!accessToken || accessToken === 'demo') throw new Error('The server did not return a valid access token.');
  const target = storage();
  if (!target) throw new Error('Session storage unavailable.');
  target.setItem(TOKEN_KEY, accessToken);
  target.setItem(ROLE_KEY, role);
}

export function saveRole(role: AppRole): void {
  storage()?.setItem(ROLE_KEY, role);
}

export function getStoredRole(): AppRole | null {
  const role = storage()?.getItem(ROLE_KEY);
  return role === 'hospital' || role === 'donor' || role === 'bank' || role === 'admin' ? role : null;
}

export function clearAuthSession(): void {
  storage()?.removeItem(TOKEN_KEY);
  storage()?.removeItem(ROLE_KEY);
}
