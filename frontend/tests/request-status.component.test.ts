import test from 'node:test';
import assert from 'node:assert/strict';
import { JSDOM } from 'jsdom';
import React, { act } from 'react';
import { createRoot } from 'react-dom/client';
import { MemoryRouter } from 'react-router-dom';
import { createServer } from 'vite';
import react from '@vitejs/plugin-react';

test('Request Status hides matching for closed requests and keeps active matching usable', async t => {
  const dom = new JSDOM('<div id="root"></div>', { url: 'http://localhost/app/status' });
  Object.assign(globalThis, {
    window: dom.window,
    document: dom.window.document,
    localStorage: dom.window.localStorage,
    IS_REACT_ACT_ENVIRONMENT: true,
  });
  localStorage.setItem('raktsetu.accessToken', 'test-token');
  const vite = await createServer({
    configFile: false,
    plugins: [react()],
    define: { 'import.meta.env.VITE_USE_MOCKS': '"false"' },
    server: { middlewareMode: true, hmr: false },
    appType: 'custom',
  });
  const rootElement = document.getElementById('root')!;
  const root = createRoot(rootElement);
  try {
    const { RequestStatus } = await vite.ssrLoadModule('/src/pages/Bank.tsx');
    const { Provider } = await vite.ssrLoadModule('/src/store.tsx');
    const { organizationService } = await vite.ssrLoadModule('/src/services/hospitalService.ts');
    const { requestService } = await vite.ssrLoadModule('/src/services/requestService.ts');
    const { matchingService } = await vite.ssrLoadModule('/src/services/matchingService.ts');
    const { notificationService } = await vite.ssrLoadModule('/src/services/notificationService.ts');
    organizationService.load = async () => ({ name: 'Central Hospital', city: 'Pune', verified: true });
    notificationService.list = async () => [];
    notificationService.unreadCount = async () => 0;

    let status = 'CREATED';
    let bankMatches: unknown[] = [];
    const requestedCodes: string[] = [];
    requestService.listMine = async () => [{
      id: 'REQ-1', group: 'O-', component: 'RBC', units: 2, urgency: 'URGENT',
      hospital: 'Central Hospital', city: 'Pune', status,
    }];
    matchingService.bloodBanks = async (code: string) => {
      requestedCodes.push(code);
      return bankMatches;
    };
    const button = (label: string) => Array.from(rootElement.querySelectorAll('button'))
      .find(element => element.textContent === label);

    await act(async () => {
      root.render(React.createElement(MemoryRouter, null,
        React.createElement(Provider, null, React.createElement(RequestStatus))));
    });

    await t.test('active request displays no-stock feedback and refreshes matches', async () => {
      assert.match(rootElement.textContent!, /Verified blood bank matches/);
      assert.match(rootElement.textContent!, /No compatible inventory found/);
      bankMatches = [{ bloodBankProfileId: 'bank-1', name: 'Pune Blood Bank', city: 'Pune',
        bloodGroup: 'O-', component: 'RBC', availableUnits: 4, requestedUnits: 2, canFulfill: true }];
      const before = requestedCodes.length;
      const refresh = button('Refresh matches');
      assert.ok(refresh);
      await act(async () => refresh.click());
      assert.deepEqual(requestedCodes.slice(before), ['REQ-1']);
      assert.match(rootElement.textContent!, /Pune Blood Bank/);
    });

    for (const [closedStatus, message] of [
      ['FULFILLED', 'This blood request has been fulfilled.'],
      ['CANCELLED', 'This blood request has been cancelled.'],
    ]) {
      await t.test(closedStatus, async () => {
        status = closedStatus;
        await act(async () => button('Refresh')!.click());
        assert.equal(rootElement.querySelector('[role="status"]')?.textContent, message);
        assert.equal(button('Refresh matches'), undefined);
        assert.doesNotMatch(rootElement.textContent!, /Verified blood bank matches|No compatible inventory found|Pune Blood Bank/);
      });
    }
  } finally {
    await act(async () => root.unmount());
    await vite.close();
    dom.window.close();
  }
});
