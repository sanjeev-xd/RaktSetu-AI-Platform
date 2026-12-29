import { defineConfig, loadEnv } from 'vite';
import react from '@vitejs/plugin-react';
import { validateCloudBuild, validatePilotBuild } from './src/services/runtimeMode.ts';

let apiOrigin = '';
let pilotOpen = false;
export default defineConfig(({ mode, command }) => ({
  plugins: [react(), {
    name: 'pilot-access-gate',
    apply: (_config, env) => env.mode === 'pilot',
    configResolved(config) {
      if (command !== 'build') throw new Error('Pilot is build-only.');
      const env = loadEnv(mode, config.root, ['VITE_', 'RAKTSETU_PILOT_RELEASE']);
      apiOrigin = new URL(validatePilotBuild(env, config.isProduction)).origin;
      pilotOpen = env.RAKTSETU_PILOT_RELEASE === 'invite-only-v1';
    },
    transformIndexHtml: {
      order: 'pre',
      handler(html) {
        if (pilotOpen) return html;
        return `<!doctype html><html lang="en"><head><meta charset="utf-8">
          <meta http-equiv="Content-Security-Policy" content="default-src 'none'; base-uri 'none'; form-action 'none'">
          <meta name="viewport" content="width=device-width, initial-scale=1">
          <title>RaktSetu AI | Private pilot</title></head><body><main>
          <h1>RaktSetu AI</h1><p>Private pilot access is closed.</p>
          <p>Registration is unavailable. This site cannot handle emergencies.</p>
          </main></body></html>`;
      },
    },
  }, {
    name: 'cloud-configuration',
    transformIndexHtml(html) {
      const pilot = mode === 'pilot' && pilotOpen;
      if ((!pilot && mode !== 'cloud') || command !== 'build') return html;
      html = html.replace('<head>', `<head><meta http-equiv="Content-Security-Policy" content="default-src 'self'; object-src 'none'; base-uri 'none'; form-action 'self'; connect-src 'self' ${apiOrigin}; img-src 'self' data: blob:; style-src 'self' 'unsafe-inline' https://fonts.googleapis.com; font-src 'self' https://fonts.gstatic.com">`);
      if (pilot) return html.replace('<body>', `<body><aside role="note" class="bg-amber-100 px-4 py-3 text-center text-sm text-amber-950">
        <strong>Private pilot &middot; Invitation required.</strong> No emergency response.
        Do not enter patient details. Experimental AI uses synthetic examples only.</aside>`);
      return html.replace('<body>', `<body><aside class="bg-amber-100 px-4 py-3 text-center text-sm text-amber-950">
        <strong>Synthetic demo only.</strong> No real people, medical details, passwords from other sites or emergency requests.
        <details><summary class="cursor-pointer">Sample inputs for this demo</summary>
        Use Demo Donor, Demo Hospital, Demo Bank or Demo Contact. For registration choose an unused number,
        e.g. demo1234@example.invalid and 0000001234. Use Demo City, Demo Site, DEMOH1234 or DEMOB1234,
        birth date 1990-01-01, coordinates 0 and 0, and Demo Reason for comments. Use a unique throwaway password.
        Assistance requests are simulated. Nobody will be contacted.</details></aside>`);
    },
    configResolved(config) {
      if (mode === 'cloud' && command === 'build') {
        apiOrigin = new URL(validateCloudBuild(loadEnv(mode, config.root), config.isProduction)).origin;
      }
    },
  }],
}));
