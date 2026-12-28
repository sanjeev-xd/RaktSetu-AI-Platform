import assert from 'node:assert/strict';
import test from 'node:test';
import {JSDOM} from 'jsdom';
import React, {act} from 'react';
import {createRoot} from 'react-dom/client';

import {createServer} from 'vite';
import react from '@vitejs/plugin-react';

test('AI10 blocks unsafe or disabled views and retries only transient failures', async () => {
  const dom = new JSDOM('<div id="root"></div>', {url: 'http://localhost/'});
  Object.assign(globalThis, {window: dom.window, document: dom.window.document,
    localStorage: dom.window.localStorage, IS_REACT_ACT_ENVIRONMENT: true});
  const vite = await createServer({configFile: false, plugins: [react()], cacheDir: 'node_modules/.vite-ai10',
    server: {middlewareMode: true, hmr: false}, appType: 'custom'});
  const el = document.getElementById('root')!;
  const root = createRoot(el);
  try {
    const {api} = await vite.ssrLoadModule('/src/services/api.ts');
    const {default: Panel} = await vite.ssrLoadModule('/src/pages/AiIntelligencePanel.tsx');
    let state = '';
    let activated = false;
    const calls: string[] = [];
    const envelope = (data: unknown) => ({data: {synthetic: true, productionReady: false,
      clinicalReviewRequired: true, fixture: 'synthetic-v1', apiVersion: 'v1', data}});
    api.get = async (url: string) => url.endsWith('/status')
      ? {data: {state, retryable: state === 'unavailable'}} : envelope({modelActivated: activated});
    api.post = async (url: string) => {
      calls.push(url);
      return envelope({assessments: []});
    };
    for (const mode of ['disabled', 'misconfigured', 'unsafe', 'unknown', 'ready', 'unavailable']) {
      state = mode;
      activated = mode === 'ready';
      await act(async () => root.render(React.createElement(Panel, {key: mode})));
      assert.ok(el.querySelector('[role=alert]'));
      assert.match(el.textContent!, /Clinical review required/);
      assert.equal(el.querySelectorAll('button').length, mode === 'unavailable' ? 1 : 0);
      assert.equal(calls.length, 0);
    }
    state = 'ready';
    activated = false;
    await act(async () => el.querySelector('button')!.click());
    for (const index of [1, 2]) {
      await act(async () => el.querySelectorAll('button')[index].click());
    }
    assert.deepEqual(calls, ['shortage/assess', 'inventory/assess', 'donors/recommend']
      .map(path => '/admin/ai/intelligence/' + path));
    assert.match(el.textContent!, /Model activation is disabled/);
  } finally {
    await act(async () => root.unmount());
    await vite.close();
    dom.window.close();
  }
});
