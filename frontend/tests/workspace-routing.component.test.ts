import test from 'node:test';
import assert from 'node:assert/strict';
import { JSDOM } from 'jsdom';
import React, { act } from 'react';
import { createRoot } from 'react-dom/client';
import { MemoryRouter, useLocation } from 'react-router-dom';
import { createServer } from 'vite';
import react from '@vitejs/plugin-react';

test('pilot workspace deep link redirects signed-out users and loads the shell after sign-in', async () => {
  const dom = new JSDOM('<div id="root"></div>', { url: 'http://localhost/app/settings' });
  Object.assign(globalThis, {
    window: dom.window, document: dom.window.document, localStorage: dom.window.localStorage, Element: dom.window.Element, HTMLElement: dom.window.HTMLElement, SVGElement: dom.window.SVGElement,
    IS_REACT_ACT_ENVIRONMENT: true,
  });
  const originalFetch = globalThis.fetch;
  globalThis.fetch = async () => new Response('{"status":"UP"}');
  const vite = await createServer({
    mode: 'pilot', configFile: false, envDir: false,
    plugins: [react(), { name: 'test-pilot', configResolved(config) { config.env.VITE_USE_MOCKS = 'false'; config.env.VITE_API_BASE_URL = 'https://fixture.invalid/api'; } }],
    server: { middlewareMode: true, hmr: false }, appType: 'custom',
  });
  const element = document.getElementById('root')!;
  const root = createRoot(element);
  try {
    const { default: App } = await vite.ssrLoadModule('/src/App.tsx');
    const { Provider } = await vite.ssrLoadModule('/src/store.tsx');
    const { saveAuthSession } = await vite.ssrLoadModule('/src/services/authSession.ts');
    const { notificationService } = await vite.ssrLoadModule('/src/services/notificationService.ts');
    notificationService.unreadCount = async () => 0;
    notificationService.list = async () => [];
    function CurrentPath() {
      return React.createElement('output', {}, useLocation().pathname);
    }
    const render = (key: string) => root.render(React.createElement(MemoryRouter, {
      key, initialEntries: ['/app/settings'],
    }, React.createElement(CurrentPath), React.createElement(Provider, {}, React.createElement(App))));
    await act(async () => render('signed-out'));
    assert.equal(element.querySelector('output')?.textContent, '/login');
    assert.equal(element.querySelector('#dashboard-content'), null);

    saveAuthSession('fixture-token', 'donor');
    await act(async () => render('signed-in'));
    for (let attempt = 0; attempt < 50 && !element.querySelector('#dashboard-content'); attempt++) {
      await act(async () => new Promise(resolve => setTimeout(resolve, 100)));
    }
    assert.equal(element.querySelector('output')?.textContent, '/app/settings');
    assert.ok(element.querySelector('#dashboard-content'));
    assert.ok(element.querySelector('nav a[href="/app/settings"]'));
  } finally {
    await act(async () => root.unmount());
    await vite.close();
    dom.window.close();
    globalThis.fetch = originalFetch;
  }
});


