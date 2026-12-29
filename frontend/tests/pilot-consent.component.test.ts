import test from 'node:test';
import assert from 'node:assert/strict';
import { JSDOM } from 'jsdom';
import React, { act } from 'react';
import { createRoot } from 'react-dom/client';
import { MemoryRouter } from 'react-router-dom';
import { createServer } from 'vite';
import react from '@vitejs/plugin-react';

test('pilot donor can cancel contact sharing before any decision is sent', async () => {
  const dom = new JSDOM('<div id="root"></div>', {url:'http://localhost/app'});
  Object.assign(globalThis, {window:dom.window, document:dom.window.document,
    localStorage:dom.window.localStorage, IS_REACT_ACT_ENVIRONMENT:true});
  const vite = await createServer({mode:'pilot', configFile:false, envDir:false,
    plugins:[react(), {name:'test-pilot', configResolved(config) { config.env.VITE_USE_MOCKS = 'false'; }}],
    server:{middlewareMode:true,hmr:false},appType:'custom'});
  const element = document.getElementById('root')!;
  const root = createRoot(element);
  try {
    const { DonorHome } = await vite.ssrLoadModule('/src/pages/Donor.tsx');
    const { Provider } = await vite.ssrLoadModule('/src/store.tsx');
    const session = await vite.ssrLoadModule('/src/services/authSession.ts');
    const { donorService } = await vite.ssrLoadModule('/src/services/donorService.ts');
    const { notificationService } = await vite.ssrLoadModule('/src/services/notificationService.ts');
    session.saveAuthSession('test-token','donor');
    assert.equal(localStorage.length,0);
    notificationService.list = async () => [];
    notificationService.unreadCount = async () => 0;
    donorService.profile = async () => ({verificationStatus:'APPROVED',availability:'AVAILABLE',
      donationIntervalPassed:true,bloodGroup:'O_NEGATIVE',donationDates:[],city:'Pune'});
    donorService.requests = async () => [{id:'contact',requestCode:'REQ-123',hospital:'Fixture Hospital',
      status:'PENDING',requestStatus:'CREATED',group:'O_NEGATIVE',component:'RBC',createdAt:'2026-01-01'}];
    const decisions: unknown[][] = [];
    donorService.respond = async (...args:unknown[]) => { decisions.push(args); };
    await act(async () => root.render(React.createElement(MemoryRouter, {},
      React.createElement(Provider, {}, React.createElement(DonorHome)))));
    const accept = Array.from(element.querySelectorAll('button')).find(b=>b.textContent==='Accept');
    assert.ok(accept);
    let prompt = '';
    window.confirm = text => {prompt=String(text); return false;};
    await act(async () => accept.click());
    assert.match(prompt,/name and phone number with Fixture Hospital/);
    assert.equal(decisions.length,0);
    window.confirm = () => true;
    await act(async () => accept.click());
    assert.deepEqual(decisions,[['contact','ACCEPTED',true]]);
  } finally {
    await act(async () => root.unmount());
    await vite.close();
    dom.window.close();
  }
});
