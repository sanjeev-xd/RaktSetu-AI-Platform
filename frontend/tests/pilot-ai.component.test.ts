import test from 'node:test';
import assert from 'node:assert/strict';
import { JSDOM } from 'jsdom';
import React, { act } from 'react';
import { createRoot } from 'react-dom/client';
import { createServer } from 'vite';
import react from '@vitejs/plugin-react';

test('pilot keeps AI10 and registry details while removing activation controls', async () => {
  const dom = new JSDOM('<div id="root"></div>', {url:'http://localhost/app'});
  Object.assign(globalThis, {window:dom.window, document:dom.window.document,
    localStorage:dom.window.localStorage, IS_REACT_ACT_ENVIRONMENT:true});
  const vite = await createServer({configFile:false, mode:'pilot', envDir:false,
    plugins:[react(), {name:'test-pilot', configResolved(config){config.env.VITE_USE_MOCKS='false';}}],
    server:{middlewareMode:true,hmr:false}, appType:'custom'});
  const element = document.getElementById('root')!;
  const root = createRoot(element);
  try {
    const {aiAdminService} = await vite.ssrLoadModule('/src/services/aiAdminService.ts');
    aiAdminService.listModels = async () => ({totalPages:1, content:[
      {id:'fixture', modelType:'DONOR_RESPONSE', modelName:'Example', modelStatus:'INACTIVE'}
    ]});
    const {default: AdminAI} = await vite.ssrLoadModule('/src/pages/AdminAI.tsx');
    await act(async () => { root.render(React.createElement(AdminAI)); });
    assert.match(element.textContent!, /fixed synthetic examples/);
    assert.match(element.textContent!, /Experimental Intelligence/);
    assert.match(element.textContent!, /Example.*Details/);
    assert.doesNotMatch(element.textContent!, /Register model|Activate|Deactivate|Edit/);
  } finally {
    await act(async () => root.unmount());
    await vite.close();
    dom.window.close();
  }
});
