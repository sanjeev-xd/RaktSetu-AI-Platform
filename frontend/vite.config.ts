import { defineConfig, loadEnv } from 'vite';
import react from '@vitejs/plugin-react';
import { validateCloudBuild } from './src/services/runtimeMode.ts';

let apiOrigin = '';
export default defineConfig(({ mode, command }) => ({
  plugins: [react(), {
    name: 'cloud-configuration',
    transformIndexHtml(html) {
      if (mode !== 'cloud' || command !== 'build') return html;
      html = html.replace('<head>', `<head><meta http-equiv="Content-Security-Policy" content="default-src 'self'; object-src 'none'; base-uri 'none'; form-action 'self'; connect-src 'self' ${apiOrigin}; img-src 'self' data: blob:; style-src 'self' 'unsafe-inline' https://fonts.googleapis.com; font-src 'self' https://fonts.gstatic.com">`);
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
