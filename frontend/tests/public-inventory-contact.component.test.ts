import assert from 'node:assert/strict';
import test from 'node:test';
import {JSDOM} from 'jsdom';
import React, {act} from 'react';
import {createRoot} from 'react-dom/client';
import {MemoryRouter} from 'react-router-dom';
import {createServer} from 'vite';
import react from '@vitejs/plugin-react';

test('mock inventory lists non-dialable contacts and exposes no contact action', async () => {
  const dom = new JSDOM('<div id="root"></div>', {url: 'http://localhost/find-blood'});
  Object.assign(globalThis, {window: dom.window, document: dom.window.document,
    localStorage: dom.window.localStorage, IS_REACT_ACT_ENVIRONMENT: true});
  const vite = await createServer({
    configFile: false,
    plugins: [react()],
    define: {'import.meta.env.VITE_USE_MOCKS': '"true"'},
    server: {middlewareMode: true, hmr: false},
    appType: 'custom',
  });
  const element = document.getElementById('root')!;
  const root = createRoot(element);
  try {
    const {default: FindBlood} = await vite.ssrLoadModule('/src/pages/FindBlood.tsx');
    const {Provider} = await vite.ssrLoadModule('/src/store.tsx');
    await act(async () => root.render(React.createElement(MemoryRouter, null,
      React.createElement(Provider, null, React.createElement(FindBlood)))));
    const search = Array.from(element.querySelectorAll('button')).find(button => button.textContent === 'Find blood');
    assert.ok(search);
    await act(async () => {
      search.click();
      await new Promise(resolve => setTimeout(resolve, 750));
    });
    assert.equal(Array.from(element.querySelectorAll('li')).filter(row =>
      row.textContent?.includes('Demo contact unavailable')).length, 4);
    assert.equal(element.querySelector('a[href^="tel:"], input[type="tel"]'), null);
    assert.doesNotMatch(element.textContent!, /\+\d[\d -]{7,}\d/);
  } finally {
    await act(async () => root.unmount());
    await vite.close();
    dom.window.close();
  }
});
