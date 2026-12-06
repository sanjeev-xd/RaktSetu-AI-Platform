import test from 'node:test';
import assert from 'node:assert/strict';
import { JSDOM } from 'jsdom';
import React, { act } from 'react';
import { createRoot } from 'react-dom/client';
import { MemoryRouter } from 'react-router-dom';
import { createServer } from 'vite';
import react from '@vitejs/plugin-react';

test('BankRequests does not retry a confirmed release when assignment refresh fails', async () => {
  const dom = new JSDOM('<!doctype html><html><body><div id="root"></div></body></html>', {
    url: 'http://localhost/app/bank/requests',
  });
  Object.assign(globalThis, {
    window: dom.window,
    document: dom.window.document,
    localStorage: dom.window.localStorage,
    HTMLElement: dom.window.HTMLElement,
    MouseEvent: dom.window.MouseEvent,
    addEventListener: dom.window.addEventListener.bind(dom.window),
    removeEventListener: dom.window.removeEventListener.bind(dom.window),
    IS_REACT_ACT_ENVIRONMENT: true,
  });
  Object.defineProperty(globalThis, 'navigator', { configurable: true, value: dom.window.navigator });
  localStorage.setItem('raktsetu.accessToken', 'test-token');

  const vite = await createServer({
    configFile: false,
    root: process.cwd(),
    plugins: [react()],
    define: {
      'import.meta.env.VITE_USE_MOCKS': '"false"',
      'import.meta.env.VITE_API_BASE_URL': '""',
    },
    server: { middlewareMode: true },
    appType: 'custom',
  });

  const { BankRequests } = await vite.ssrLoadModule('/src/pages/Bank.tsx');
  const { bloodBankRequestService } = await vite.ssrLoadModule('/src/services/bloodBankRequestService.ts');
  const { inventoryService } = await vite.ssrLoadModule('/src/services/inventoryService.ts');
  const originalListForBank = bloodBankRequestService.listForBank;
  const originalConfirmRelease = bloodBankRequestService.confirmRelease;
  const originalListMine = inventoryService.listMine;
  const target = {
    assignmentId: 'assign-target', requestCode: 'REQ-1', hospitalName: 'Central Hospital', city: 'Pune',
    bloodGroup: 'O_NEGATIVE', component: 'RBC', units: 2, urgency: 'URGENT', status: 'ACCEPTED',
    createdAt: '2026-11-27T10:00:00Z', respondedAt: '2026-11-27T10:05:00Z', closedAt: null, fulfilledAt: null,
  };
  const competingPending = { ...target, assignmentId: 'assign-pending', status: 'PENDING', respondedAt: null };
  const competingAccepted = { ...target, assignmentId: 'assign-accepted' };
  const unrelated = { ...target, assignmentId: 'assign-other', requestCode: 'REQ-OTHER' };
  const release = {
    releaseId: 'release-1', requestCode: 'REQ-1', assignmentId: 'assign-target', releasedUnits: 2,
    releasedAt: '2026-11-27T10:10:00Z', lines: [],
  };
  let assignmentRefreshCount = 0;
  let releaseCallCount = 0;
  bloodBankRequestService.listForBank = async () => {
    assignmentRefreshCount += 1;
    if (assignmentRefreshCount > 1) throw new Error('assignment refresh failed');
    return [target, competingPending, competingAccepted, unrelated];
  };
  bloodBankRequestService.confirmRelease = async () => {
    releaseCallCount += 1;
    return release;
  };
  inventoryService.listMine = async () => [];

  const rootElement = document.getElementById('root')!;
  const root = createRoot(rootElement);
  try {
    await act(async () => {
      root.render(React.createElement(MemoryRouter, null, React.createElement(BankRequests)));
    });
    const releaseButton = [...document.querySelectorAll('button')]
      .find(button => button.textContent?.includes('Confirm Blood Release'))!;
    assert.ok(releaseButton);
    await act(async () => { releaseButton.dispatchEvent(new MouseEvent('click', { bubbles: true })); });
    const confirmButton = [...document.querySelectorAll('button')]
      .find(button => button.textContent === 'Confirm release')!;
    assert.ok(confirmButton);
    await act(async () => {
      confirmButton.dispatchEvent(new MouseEvent('click', { bubbles: true }));
      await new Promise(resolve => setTimeout(resolve, 0));
    });

    assert.equal(releaseCallCount, 1);
    assert.equal(assignmentRefreshCount, 2);
    const articles = [...document.querySelectorAll('article')];
    const statusFor = (code: string) => articles.find(article => article.textContent?.includes(code))?.querySelector('span')?.textContent;
    assert.equal(statusFor('REQ-1'), 'Fulfilled');
    assert.equal(articles[1]?.querySelector('span')?.textContent, 'Closed — request fulfilled');
    assert.equal(articles[2]?.querySelector('span')?.textContent, 'Closed — request fulfilled');
    assert.equal(articles[3]?.querySelector('span')?.textContent, 'Accepted');
    assert.match(document.querySelector('[role="alert"]')?.textContent ?? '', /Release succeeded, but assignment data was reconciled locally from the confirmed release/);
  } finally {
    await act(async () => root.unmount());
    bloodBankRequestService.listForBank = originalListForBank;
    bloodBankRequestService.confirmRelease = originalConfirmRelease;
    inventoryService.listMine = originalListMine;
    await vite.close();
    dom.window.close();
  }
});
