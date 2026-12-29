export function validatePilotBuild(env: Record<string, string>, production: boolean): string {
  const api = validateCloudBuild(env, production);
  if (!/^https:\/\/[a-z0-9][a-z0-9-]*\.onrender\.com\/api$/.test(api)
      || ['raktsetu-ai-platform', 'raktsetu-frontend-vnwf', 'raktsetu-ai-2aoy']
        .some(host => api === `https://${host}.onrender.com/api`)) {
    throw new Error('Pilot requires its own Render backend.');
  }
  return api;
}

export function isMockMode(productionBuild: boolean, configuredValue: string | undefined): boolean {
  return !productionBuild && configuredValue !== 'false';
}

export function validateCloudBuild(env: Record<string, string>, production: boolean): string {
  if (!production || env.VITE_USE_MOCKS !== 'false') {
    throw new Error('Cloud builds require production mode and VITE_USE_MOCKS=false.');
  }
  if (Object.keys(env).some(key => key.startsWith('VITE_') &&
      !['VITE_API_BASE_URL', 'VITE_USE_MOCKS'].includes(key))) {
    throw new Error('Unexpected public variable. Keep secrets outside Vite.');
  }
  const value = env.VITE_API_BASE_URL;
  if (!/^https:\/\/(?:[a-z0-9](?:[a-z0-9-]*[a-z0-9])?\.)+[a-z]{2,}\/api$/.test(value)
      || new URL(value).hostname.endsWith('.localhost')) {
    throw new Error('Set VITE_API_BASE_URL to the exact HTTPS backend URL ending in /api.');
  }
  return value;
}
