import test from 'node:test';
import assert from 'node:assert/strict';
import { JSDOM } from 'jsdom';
import React, { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { MemoryRouter } from 'react-router-dom';
import { createServer } from 'vite';
import reactPlugin from '@vitejs/plugin-react';

async function harness(route: string, modulePath: string, exportName: string) {
  const dom = new JSDOM('<!doctype html><html><body><div id="root"></div></body></html>', {
    url: `http://localhost${route}`,
  });
  Object.assign(globalThis, {
    window: dom.window,
    document: dom.window.document,
    localStorage: dom.window.localStorage,
    HTMLElement: dom.window.HTMLElement,
    MouseEvent: dom.window.MouseEvent,
    Event: dom.window.Event,
    addEventListener: dom.window.addEventListener.bind(dom.window),
    removeEventListener: dom.window.removeEventListener.bind(dom.window),
    IS_REACT_ACT_ENVIRONMENT: true,
  });
  Object.defineProperty(globalThis, 'navigator', { configurable: true, value: dom.window.navigator });
  Object.defineProperty(globalThis, 'ResizeObserver', {
    configurable: true,
    value: class { observe() {} unobserve() {} disconnect() {} },
  });
  localStorage.setItem('raktsetu.accessToken', 'test-token');
  const vite = await createServer({
    configFile: false,
    root: process.cwd(),
    plugins: [reactPlugin()],
    define: {
      'import.meta.env.VITE_USE_MOCKS': '"false"',
      'import.meta.env.VITE_API_BASE_URL': '""',
    },
    server: { middlewareMode: true },
    appType: 'custom',
  });
  const module = await vite.ssrLoadModule(modulePath);
  const component = module[exportName] as React.ComponentType;
  const rootNode = document.getElementById('root')!;
  const root: Root = createRoot(rootNode);
  return {
    dom,
    module,
    vite,
    rootNode,
    async mount(props: Record<string, unknown> = {}) {
      await act(async () => {
        root.render(React.createElement(MemoryRouter, { initialEntries: [route] }, React.createElement(component, props)));
      });
    },
    async cleanup() {
      await act(async () => root.unmount());
      await vite.close();
      dom.window.close();
    },
  };
}

async function settle() {
  await act(async () => { await new Promise(resolve => setTimeout(resolve, 10)); });
}

function setInput(dom: JSDOM['window'], input: HTMLInputElement, value: string) {
  const reactPropsKey = Object.keys(input).find(key => key.startsWith('__reactProps$'))!;
  (input as any)[reactPropsKey].onChange({ target: { value } });
}

function setSelect(dom: JSDOM['window'], select: HTMLSelectElement, value: string) {
  const reactPropsKey = Object.keys(select).find(key => key.startsWith('__reactProps$'))!;
  (select as any)[reactPropsKey].onChange({ target: { value } });
}

const requestRow = (requestCode: string) => ({
  id: requestCode,
  requestCode,
  hospitalName: 'City Hospital',
  city: 'Pune',
  group: 'O_POSITIVE',
  component: 'RBC',
  units: 2,
  urgency: 'URGENT',
  status: 'FULFILLED',
  createdAt: '2026-12-01T12:00:00Z',
  matchedContacts: 1,
  acceptedContacts: 1,
  completedDonations: 0,
});

test('Admin analytics shows urgent counts and explains its existing completion metric', async () => {
  const h = await harness('/app/admin/analytics', '/src/pages/AdminMonitoring.tsx', 'AdminAnalytics');
  const { adminService } = await h.vite.ssrLoadModule('/src/services/adminService.ts');
  const original = adminService.analytics;
  adminService.analytics = async () => ({
    donorsByBloodGroup: { O_POSITIVE: 4 }, requestsByBloodGroup: { AB_NEGATIVE: 2 },
    monthlyRequests: [], monthlyCompletedDonations: [], hospitalRegistrations: [], bloodBankRegistrations: [],
    emergencyRequests: 3, urgentRequests: 5, routineRequests: 7, requestCompletionRate: 25,
    availableDonors: 0, unavailableDonors: 0, hospitalsPending: 0, hospitalsVerified: 0,
    bloodBanksPending: 0, bloodBanksVerified: 0,
  });
  try {
    await h.mount();
    await settle();
    assert.match(h.rootNode.textContent ?? '', /Urgent requests\s*5/);
    assert.match(h.rootNode.textContent ?? '', /Requests with completed donor contacts/);
    assert.match(h.rootNode.textContent ?? '', /Existing rate based on completed donor-contact records/);
  } finally {
    adminService.analytics = original;
    await h.cleanup();
  }
});

test('Admin user search error clears stale rows and labels account verification separately', async () => {
  const h = await harness('/app/admin/users', '/src/pages/More.tsx', 'AdminData');
  const { adminService } = await h.vite.ssrLoadModule('/src/services/adminService.ts');
  const original = adminService.users;
  let failOnce = true;
  adminService.users = async (params: Record<string, unknown> = {}) => {
    if (params.search === 'fail' && failOnce) { failOnce = false; throw new Error('user search unavailable'); }
    return { content: [{ id: 'user-1', name: params.search ? 'Retried User' : 'Sample User', email: 'sample@example.org', role: 'DONOR', enabled: true, verified: true, createdAt: '2026-12-01T12:00:00Z' }], page: 0, size: 20, totalElements: 1, totalPages: 1 };
  };
  try {
    await h.mount({ kind: 'users' });
    await settle();
    assert.match(h.rootNode.textContent ?? '', /Sample User/);
    assert.match(h.rootNode.textContent ?? '', /Account verified flag/);
    assert.match(h.rootNode.textContent ?? '', /Hospital and blood bank approval is tracked separately/);
    const search = h.rootNode.querySelector<HTMLInputElement>('input[placeholder="Search name, email or user ID"]')!;
    await act(async () => setInput(h.dom.window, search, 'fail'));
    const button = [...h.rootNode.querySelectorAll('button')].find(item => item.textContent === 'Search')!;
    await act(async () => { button.dispatchEvent(new MouseEvent('click', { bubbles: true })); });
    await settle();
    assert.doesNotMatch(h.rootNode.textContent ?? '', /Sample User/);
    assert.ok(h.rootNode.querySelector('[role="alert"]'));
    await act(async () => { button.dispatchEvent(new MouseEvent('click', { bubbles: true })); });
    await settle();
    assert.match(h.rootNode.textContent ?? '', /Retried User/);
  } finally {
    adminService.users = original;
    await h.cleanup();
  }
});


test('Admin request monitor applies search, resets pagination, supports FULFILLED, and clears failed results', async () => {
  const h = await harness('/app/admin/requests', '/src/pages/AdminMonitoring.tsx', 'AdminRequests');
  const { adminService } = await h.vite.ssrLoadModule('/src/services/adminService.ts');
  const original = adminService.requests;
  const calls: Record<string, unknown>[] = [];
  let failOnce = true;
  adminService.requests = async (params: Record<string, unknown> = {}) => {
    calls.push(params);
    if (params.search === 'fail' && failOnce) { failOnce = false; throw new Error('request lookup failed'); }
    return { content: [requestRow(params.search ? String(params.search).toUpperCase() : 'REQ-INITIAL')], page: Number(params.page ?? 0), size: 20, totalElements: 2, totalPages: 2 };
  };
  try {
    await h.mount();
    await settle();
    assert.match(h.rootNode.textContent ?? '', /REQ-INITIAL/);
    const statusSelect = [...h.rootNode.querySelectorAll('select')].find(select =>
      [...select.options].some(option => option.value === 'FULFILLED'))!;
    assert.ok(statusSelect, 'FULFILLED is offered by the status filter');
    setSelect(h.dom.window, statusSelect, 'FULFILLED');
    await settle();
    assert.equal(calls.at(-1)?.status, 'FULFILLED');

    const next = [...h.rootNode.querySelectorAll('button')].find(button => button.textContent === 'Next')!;
    await act(async () => { next.dispatchEvent(new MouseEvent('click', { bubbles: true })); });
    await settle();
    assert.equal(calls.at(-1)?.page, 1);

    const search = h.rootNode.querySelector<HTMLInputElement>('input[placeholder="Request code"]')!;
    await act(async () => setInput(h.dom.window, search, 'REQ-NEW'));
    const apply = [...h.rootNode.querySelectorAll('button')].find(button => button.textContent === 'Apply request code search')!;
    await act(async () => { apply.dispatchEvent(new MouseEvent('click', { bubbles: true })); });
    await settle();
    assert.equal(calls.at(-1)?.search, 'REQ-NEW');
    assert.equal(calls.at(-1)?.page, 0, 'new search resets pagination');
    assert.match(h.rootNode.textContent ?? '', /REQ-NEW/);

    await act(async () => setInput(h.dom.window, search, 'fail'));
    await act(async () => { apply.dispatchEvent(new MouseEvent('click', { bubbles: true })); });
    await settle();
    assert.doesNotMatch(h.rootNode.textContent ?? '', /REQ-NEW/);
    assert.match(h.rootNode.querySelector('[role="alert"]')?.textContent ?? '', /request lookup failed/i);
    await act(async () => { apply.dispatchEvent(new MouseEvent('click', { bubbles: true })); });
    await settle();
    assert.equal(calls.at(-1)?.search, 'fail', 'reapplying the same term retries the request');
    assert.match(h.rootNode.textContent ?? '', /FAIL/);
  } finally {
    adminService.requests = original;
    await h.cleanup();
  }
});

test('Admin request monitor ignores an older overlapping response', async () => {
  const h = await harness('/app/admin/requests', '/src/pages/AdminMonitoring.tsx', 'AdminRequests');
  const { adminService } = await h.vite.ssrLoadModule('/src/services/adminService.ts');
  const original = adminService.requests;
  const pending: Array<{ resolve: (value: any) => void }> = [];
  adminService.requests = (async () => new Promise(resolve => pending.push({ resolve }))) as typeof adminService.requests;
  try {
    await h.mount();
    await settle();
    const search = h.rootNode.querySelector<HTMLInputElement>('input[placeholder="Request code"]')!;
    await act(async () => setInput(h.dom.window, search, 'latest'));
    const apply = [...h.rootNode.querySelectorAll('button')].find(button => button.textContent === 'Apply request code search')!;
    await act(async () => { apply.dispatchEvent(new MouseEvent('click', { bubbles: true })); });
    await settle();
    assert.equal(pending.length, 2);
    await act(async () => pending[1].resolve({ content: [requestRow('REQ-LATEST')], page: 0, size: 20, totalElements: 1, totalPages: 1 }));
    await settle();
    await act(async () => pending[0].resolve({ content: [requestRow('REQ-OLD')], page: 0, size: 20, totalElements: 1, totalPages: 1 }));
    await settle();
    assert.match(h.rootNode.textContent ?? '', /REQ-LATEST/);
    assert.doesNotMatch(h.rootNode.textContent ?? '', /REQ-OLD/);
  } finally {
    adminService.requests = original;
    await h.cleanup();
  }
});


test('stale donor approval refreshes the visible queue without resubmitting', async () => {
  const h = await harness('/app/admin/verifications', '/src/pages/Org.tsx', 'Verification');
  const { adminService } = await h.vite.ssrLoadModule('/src/services/adminService.ts');
  const originalList = adminService.verifications;
  const originalDecision = adminService.decideVerification;
  let loads = 0;
  const revisions: number[] = [];
  adminService.verifications = async () => {
    loads++;
    return {
      totalPages: 1,
      content: [{
        profileId: 'donor-1', type: 'DONOR', name: 'Test Donor',
        email: 'donor@example.test', city: loads === 1 ? 'Pune' : 'Mumbai',
        status: 'PENDING', createdAt: '2026-12-01T12:00:00Z', reviewRevision: loads,
      }],
    };
  };
  adminService.decideVerification = async (_type: string, _id: string, _decision: string, _reason: string, revision: number) => {
    revisions.push(revision);
    throw { isAxiosError: true, response: { status: 409 } };
  };
  try {
    await h.mount();
    assert.match(h.rootNode.textContent ?? '', /Pune/);
    const approve = [...h.rootNode.querySelectorAll('button')].find(button => button.textContent === 'Approve');
    assert.ok(approve);
    await act(async () => { approve.click(); });
    assert.match(h.rootNode.textContent ?? '', /Mumbai/);
    assert.match(h.rootNode.querySelector('[role=alert]')?.textContent ?? '', /Review the refreshed queue/);
    assert.doesNotMatch(h.rootNode.textContent ?? '', /Pune/);
    assert.equal(loads, 2);
    assert.deepEqual(revisions, [1]);
  } finally {
    adminService.verifications = originalList;
    adminService.decideVerification = originalDecision;
    await h.cleanup();
  }
});


test('Verification filters, searches on the server, resets pagination, and preserves filters through decisions', async () => {
  const h = await harness('/app/verify', '/src/pages/Org.tsx', 'Verification');
  const { adminService } = await h.vite.ssrLoadModule('/src/services/adminService.ts');
  const requests: Record<string, unknown>[] = [];
  const decisions: unknown[][] = [];
  adminService.verifications = async (query: Record<string, unknown>) => {
    requests.push(query);
    const type = query.type === 'ALL' ? 'HOSPITAL' : query.type;
    return {totalPages: 3, content: [{
      profileId: 'fixture', type, name: type === 'DONOR' ? 'Rahul' : 'Fixture organization',
      email: 'fixture@example.test', city: 'Pune', status: query.status,
      reviewRevision: type === 'DONOR' ? 4 : null, createdAt: '2026-12-01T00:00:00Z',
    }]};
  };
  adminService.decideVerification = async (...args: unknown[]) => {
    decisions.push(args);
    if (args[2] === 'reject' && args[0] === 'DONOR') {
      throw {isAxiosError: true, response: {status: 409}};
    }
  };
  const button = (label: string) => [...h.rootNode.querySelectorAll('button')].find(b => b.textContent === label)!;
  const click = (label: string) => act(async () => { button(label).click(); });
  const filter = (index: number, value: string) => act(async () => {
    setSelect(h.dom.window, h.rootNode.querySelectorAll('select')[index], value);
  });
  const last = () => requests[requests.length - 1];
  try {
    await h.mount();
    assert.deepEqual(last(), {type: 'ALL', search: '', status: 'PENDING', page: 0, size: 20});
    await click('Next');
    assert.equal(last().page, 1);
    await filter(0, 'DONOR');
    assert.equal(last().page, 0);
    await click('Next');
    const search = h.rootNode.querySelector('input[type=search]') as HTMLInputElement;
    await act(async () => { setInput(h.dom.window, search, '  Rahul  '); });
    assert.equal(last().search, '');
    await click('Search');
    const active = {type: 'DONOR', search: 'Rahul', status: 'PENDING', page: 0, size: 20};
    assert.deepEqual(last(), active);
    assert.match(h.rootNode.textContent ?? '', /Rahul/);
    await click('Next');
    await filter(1, 'REJECTED');
    assert.deepEqual(last(), {...active, status: 'REJECTED'});
    assert.equal(button('Approve'), undefined);
    assert.equal(button('Reject'), undefined);
    await filter(1, 'PENDING');
    await click('Refresh');
    assert.deepEqual(last(), active);
    await click('Approve');
    assert.deepEqual(decisions[0], ['DONOR', 'fixture', 'approve', '', 4]);
    assert.deepEqual(last(), active);
    await click('Reject');
    await click('Reject verification');
    assert.equal(decisions.length, 1);
    assert.match(h.rootNode.querySelector('[role=alert]')?.textContent ?? '', /Enter a reason/);
    const reason = h.rootNode.querySelector('textarea')!;
    await act(async () => { setInput(h.dom.window, reason, 'Correct the address'); });
    await click('Reject verification');
    assert.deepEqual(decisions[1], ['DONOR', 'fixture', 'reject', 'Correct the address', 4]);
    assert.equal(decisions.length, 2);
    assert.deepEqual(last(), active);
    assert.match(h.rootNode.querySelector('[role=alert]')?.textContent ?? '', /Review the refreshed queue/);

    await filter(0, 'HOSPITAL');
    await click('Approve');
    assert.deepEqual(last(), {...active, type: 'HOSPITAL'});
    assert.deepEqual(decisions[2], ['HOSPITAL', 'fixture', 'approve', '', null]);
    await filter(0, 'BLOOD_BANK');
    await click('Reject');
    await act(async () => { setInput(h.dom.window, h.rootNode.querySelector('textarea')!, 'Licence expired'); });
    await click('Reject verification');
    assert.deepEqual(last(), {...active, type: 'BLOOD_BANK'});
    assert.deepEqual(decisions[3], ['BLOOD_BANK', 'fixture', 'reject', 'Licence expired', null]);
  } finally {
    await h.cleanup();
  }
});


test('donor profile shows the server cooldown date and keeps unrelated conflicts distinct', async () => {
  const h = await harness('/app/profile', '/src/pages/Profile.tsx', 'Profile');
  const { donorService } = await h.vite.ssrLoadModule('/src/services/donorService.ts');
  donorService.profile = async () => ({
    id: 'fixture', name: 'Fixture Donor', email: 'fixture@example.test', bloodGroup: 'O_NEGATIVE',
    dateOfBirth: '1995-03-12', city: 'Pune', availability: 'UNAVAILABLE', verificationStatus: 'APPROVED',
    nextEligibleDate: '2027-01-28', donationDates: [],
  });
  let attempts = 0;
  donorService.setAvailability = async (availability: string) => {
    assert.equal(availability, 'AVAILABLE');
    attempts++;
    const data = attempts === 1
      ? {code: 'DONATION_COOLDOWN', message: 'You cannot mark yourself available until 28 January 2027.', nextEligibleDate: '2027-01-28'}
      : {error: 'Conflict'};
    throw {isAxiosError: true, response: {status: 409, data}};
  };
  try {
    await h.mount();
    const available = () => [...h.rootNode.querySelectorAll('button')].find(button => button.textContent === 'Mark available')!;
    await act(async () => { available().click(); });
    assert.equal(h.rootNode.querySelector('[role=alert]')?.textContent,
      'You cannot mark yourself available until 28 January 2027.');
    assert.match(h.rootNode.textContent ?? '', /Availability: UNAVAILABLE/);
    assert.match(h.rootNode.textContent ?? '', /requires clinical assessment/);
    await act(async () => { available().click(); });
    assert.equal(h.rootNode.querySelector('[role=alert]')?.textContent, 'Conflict');
    assert.equal(attempts, 2);
  } finally {
    await h.cleanup();
  }
});


test('donor rewards renders loading, disabled policy, and real empty history', async () => {
  const h = await harness('/app/benefits', '/src/pages/Rewards.tsx', 'DonorRewards');
  const { api } = await h.vite.ssrLoadModule('/src/services/api.ts');
  let finish!: (value: unknown) => void;
  const summary = new Promise(resolve => { finish = resolve; });
  const calls: string[] = [];
  api.get = async (url: string) => {
    calls.push(url);
    return url.includes('/events') ? {data: {content: [], totalElements: 0}} : summary;
  };
  try {
    await h.mount();
    assert.match(h.rootNode.textContent ?? '', /Loading rewards overview/);
    await act(async () => finish({data: {
      recognitionPoints: 0, completedDonations: 0, nextEligibleDate: null,
      policy: {certificates: false, points: 0, milestone: 0, assistance: false, reminderDays: -1},
      assistanceTerms: 'Availability and clinical urgency apply.',
    }}));
    assert.deepEqual(calls, ['/donors/me/rewards', '/donors/me/rewards/events?page=0&size=20']);
    assert.match(h.rootNode.textContent ?? '', /unavailable pending policy approval/);
    assert.match(h.rootNode.textContent ?? '', /No reward records/);
  } finally { await h.cleanup(); }
});

test('donor rewards renders milestone, certificate download and benefit states', async () => {
  const h = await harness('/app/benefits', '/src/pages/Rewards.tsx', 'DonorRewards');
  const { api } = await h.vite.ssrLoadModule('/src/services/api.ts');
  const calls: string[] = [];
  const longName = 'आराध्या' + ' Amélie Fernández de la Cruz'.repeat(6);
  let attempts = 0;
  let printed = 0;
  const originalCreateUrl = URL.createObjectURL;
  const originalRevokeUrl = URL.revokeObjectURL;
  const originalAnchorClick = h.dom.window.HTMLAnchorElement.prototype.click;
  let downloaded = '';
  h.dom.window.print = () => { printed++; };
  URL.createObjectURL = () => 'blob:certificate-test';
  URL.revokeObjectURL = () => {};
  h.dom.window.HTMLAnchorElement.prototype.click = function () { downloaded = this.download; };
  const base = {donationReference: 'REQ-01234567', donationDate: '2026-12-08',
    issuedAt: '2026-12-07T18:30:00Z', issuanceDate: '2026-12-08'};
  api.get = async (url: string) => {
    calls.push(url);
    if (url.endsWith('/pdf')) {
      if (++attempts === 1) throw {isAxiosError: true, response: {status: 403}};
      return {data: new Blob(['%PDF-1.4'], {type: 'application/pdf'})};
    }
    if (!url.includes('/events')) return {data: {
      recognitionPoints: 7, completedDonations: 1, nextEligibleDate: '2027-03-01',
      policy: {certificates: true, points: 7, milestone: 2, assistance: true, reminderDays: -1},
      assistanceTerms: 'Availability and clinical urgency apply.',
    }};
    return {data: {totalElements: 4, content: [
      {...base, id: 'certificate-fixture', kind: 'CERTIFICATE', donorName: longName, issuer: 'Fixture Hospital ' + 'International Community Medical Centre '.repeat(4)},
      {...base, id: 'before-midnight', kind: 'CERTIFICATE', donorName: longName, issuer: 'Fixture Hospital',
        donationReference: 'REQ-BEFORE', donationDate: '2026-12-07', issuedAt: '2026-12-07T18:29:59Z', issuanceDate: '2026-12-07'},
      {...base, id: 'active-fixture', kind: 'BENEFIT', status: 'ACTIVE', expiresAt: '2027-06-01T00:00:00Z'},
      {...base, id: 'expired-fixture', kind: 'BENEFIT', status: 'EXPIRED', expiresAt: '2026-11-01T00:00:00Z'},
    ]}};
  };
  try {
    await h.mount();
    assert.match(h.rootNode.textContent ?? '', /1 of 2 recorded donations/);
    assert.match(h.rootNode.textContent ?? '', /Conditional assistance · Active/);
    assert.match(h.rootNode.textContent ?? '', /Conditional assistance · Expired/);
    assert.match(h.rootNode.textContent ?? '', /REQ-01234567 · 8 December 2026/);
    assert.match(h.rootNode.textContent ?? '', /REQ-BEFORE · 7 December 2026/);
    const click = (label: string) => act(async () => {
      [...h.rootNode.querySelectorAll('button')].find(button => button.textContent === label)!.click();
    });
    await click('View certificate');
    assert.equal(h.rootNode.querySelector('.certificate-name')?.textContent, longName);
    assert.equal(h.rootNode.querySelector('.certificate-header h2')?.textContent, 'Certificate of Appreciation');
    const paper = h.dom.window.document.querySelector('body > .certificate-print');
    assert.equal(paper?.querySelector('.certificate-name')?.textContent, longName);
    assert.equal(paper?.querySelector('button, nav, aside'), null);
    for (const certificate of [h.rootNode.querySelector('.donation-certificate'), paper]) {
      assert.deepEqual(Array.from(certificate!.querySelectorAll('dd')).slice(1).map(value => value.textContent),
        ['8 December 2026', '8 December 2026']);
    }
    await click('Print');
    assert.equal(printed, 1);
    assert.match(h.rootNode.textContent ?? '', /Fixture Hospital/);
    await click('Download PDF');
    assert.ok(calls.includes('/donors/me/rewards/certificates/certificate-fixture/pdf'));
    assert.match(h.rootNode.querySelector('[role=alert]')?.textContent ?? '', /do not have permission/);
    await click('Download PDF');
    assert.equal(downloaded, 'raktsetu-certificate-certificate-fixture.pdf');
    await click('Close preview');
    assert.equal(h.dom.window.document.querySelector('.certificate-print'), null);
  } finally {
    URL.createObjectURL = originalCreateUrl;
    URL.revokeObjectURL = originalRevokeUrl;
    h.dom.window.HTMLAnchorElement.prototype.click = originalAnchorClick;
    await h.cleanup();
  }
});


test('notification settings load backend categories, preserve mandatory notices, and handle save and conflict', async () => {
  const h = await harness('/app/settings', '/src/pages/NotificationSettings.tsx', 'NotificationSettings');
  const { api } = await h.vite.ssrLoadModule('/src/services/api.ts');
  const announcement = {category: 'ANNOUNCEMENTS', channel: 'IN_APP', enabled: true, mandatory: false, label: 'General announcements', description: 'Optional platform updates.'};
  const mandatory = {category: 'ESSENTIAL', channel: 'IN_APP', enabled: true, mandatory: true, label: 'Essential notifications', description: 'Account security and commitments.'};
  const inventory = {category: 'INVENTORY_REMINDERS', channel: 'IN_APP', enabled: false, mandatory: false, label: 'Optional inventory reminders', description: 'Inventory reminders.'};
  let resolveLoad!: (result: unknown) => void;
  let reads = 0;
  let attempts = 0;
  const payloads: unknown[] = [];
  api.get = async (url: string) => {
    assert.equal(url, '/users/me/notification-preferences');
    if (++reads === 1) return new Promise(resolve => { resolveLoad = resolve; });
    return {data: {revision: 4, preferences: [announcement, inventory, mandatory]}};
  };
  api.put = async (url: string, payload: unknown) => {
    assert.equal(url, '/users/me/notification-preferences');
    payloads.push(payload);
    if (++attempts === 1) throw {isAxiosError: true, response: {status: 500}};
    if (attempts === 2) throw {isAxiosError: true, response: {status: 409}};
    return {data: {revision: 5, preferences: [{...announcement, enabled: false}, inventory, mandatory]}};
  };
  const button = (name: string) => [...h.rootNode.querySelectorAll('button')].find(b => b.textContent === name)!;
  const click = (target: HTMLButtonElement) => act(async () => { target.click(); });
  const toggle = () => h.rootNode.querySelector<HTMLButtonElement>('[role=switch][aria-labelledby=label-ANNOUNCEMENTS]')!;
  try {
    await h.mount();
    assert.match(h.rootNode.textContent ?? '', /Loading notification preferences/);
    await act(async () => resolveLoad({data: {revision: 2, preferences: [announcement, inventory, mandatory]}}));
    assert.equal(h.rootNode.querySelectorAll('[role=switch]').length, 2);
    assert.match(h.rootNode.textContent ?? '', /Always enabled/);
    assert.doesNotMatch(h.rootNode.textContent ?? '', /Emergency blood requests/);
    assert.equal(toggle().getAttribute('aria-checked'), 'true');
    await click(toggle());
    assert.equal(toggle().getAttribute('aria-checked'), 'false');
    assert.match(h.rootNode.textContent ?? '', /Unsaved changes/);
    await click(button('Discard changes'));
    assert.equal(toggle().getAttribute('aria-checked'), 'true');
    await click(toggle());
    await click(button('Save changes'));
    assert.match(h.rootNode.querySelector('[role=alert]')?.textContent ?? '', /HTTP 500/);
    assert.equal(toggle().getAttribute('aria-checked'), 'false');
    await click(button('Save changes'));
    assert.match(h.rootNode.textContent ?? '', /another session/);
    assert.equal(toggle().getAttribute('aria-checked'), 'true');
    assert.equal(reads, 2);
    assert.equal(attempts, 2);
    await click(toggle());
    await click(button('Save changes'));
    assert.deepEqual(payloads[2], {expectedRevision: 4, changes: [{category: 'ANNOUNCEMENTS', channel: 'IN_APP', enabled: false}]});
    assert.match(h.rootNode.textContent ?? '', /Notification preferences saved/);
    assert.equal(button('Save changes').disabled, true);
  } finally { await h.cleanup(); }
});

test('notification settings can retry a failed initial load', async () => {
  const h = await harness('/app/settings', '/src/pages/NotificationSettings.tsx', 'NotificationSettings');
  const { api } = await h.vite.ssrLoadModule('/src/services/api.ts');
  let attempts = 0;
  api.get = async () => {
    if (++attempts === 1) throw {isAxiosError: true, response: {status: 403}};
    return {data: {revision: 0, preferences: [{
      category: 'DONATION_INVITATIONS', channel: 'IN_APP', enabled: true, mandatory: false,
      label: 'Regular donation invitations', description: 'New invitations from hospitals.',
    }]}};
  };
  try {
    await h.mount();
    assert.match(h.rootNode.querySelector('[role=alert]')?.textContent ?? '', /permission/);
    const retry = [...h.rootNode.querySelectorAll('button')].find(button => button.textContent === 'Retry')!;
    await act(async () => { retry.click(); });
    assert.match(h.rootNode.textContent ?? '', /Regular donation invitations/);
    assert.equal(h.rootNode.querySelector('[role=alert]'), null);
  } finally { await h.cleanup(); }
});

test('account deletion review renders blockers and refreshes a stale decision', async () => {
  const h = await harness('/app/account-deletion', '/src/pages/AccountLifecycle.tsx', 'AdminAccountDeletion');
  const originalFormData = globalThis.FormData;
  globalThis.FormData = h.dom.window.FormData as typeof FormData;
  const { api } = await h.vite.ssrLoadModule('/src/services/api.ts');
  const originalGet = api.get;
  const originalPost = api.post;
  const pending = {id: 'fixture', role: 'HOSPITAL', state: 'PENDING_REVIEW', revision: 3,
    requestedAt: '2026-12-03T12:00:00Z', blockers: []};
  let loads = 0;
  api.get = async (url: string) => {
    assert.equal(url, '/admin/account-deletion-requests');
    loads += 1;
    return {data: {content: [loads === 1 ? pending : {...pending, revision: 4, blockers: ['ACTIVE_BLOOD_REQUEST']}], totalPages: 1}};
  };
  api.post = async (url: string, body: unknown) => {
    assert.equal(url, '/admin/account-deletion-requests/fixture/approve');
    assert.deepEqual(body, {expectedRevision: 3, reason: ''});
    throw {isAxiosError: true, response: {status: 409}};
  };
  try {
    await h.mount();
    const approve = Array.from(h.rootNode.querySelectorAll('button')).find(button => button.textContent === 'Approve')!;
    await act(async () => approve.click());
    const form = h.rootNode.querySelector('form')!;
    await act(async () => form.dispatchEvent(new h.dom.window.Event('submit', {bubbles: true, cancelable: true})));
    await settle();
    assert.equal(loads, 2);
    assert.match(h.rootNode.textContent ?? '', /Resolve active hospital blood requests/);
    assert.equal(Array.from(h.rootNode.querySelectorAll('button')).find(button => button.textContent === 'Approve')?.disabled, true);
  } finally {
    globalThis.FormData = originalFormData;
    api.get = originalGet;
    api.post = originalPost;
    await h.cleanup();
  }
});

test('public blood assistance sends the tracking credential in a POST body and displays only generic status', async () => {
  const h = await harness('/blood-assistance/track', '/src/pages/BloodAssistance.tsx', 'TrackBloodAssistance');
  const previous = globalThis.FormData;
  globalThis.FormData = h.dom.window.FormData;
  try {
    let request: any;
    h.module.publicAssistanceClient.defaults.adapter = async config => {
      request = config;
      return { status:200,statusText:'OK',headers:{},config,data:{state:'PENDING_VERIFICATION'} };
    };
    await h.mount();
    const input = h.rootNode.querySelector<HTMLInputElement>('input[name="credential"]')!;
    const credential = 'A'.repeat(43);
    input.value = credential;
    await act(async () => {
      h.rootNode.querySelector('form')!.dispatchEvent(new h.dom.window.Event('submit',{bubbles:true,cancelable:true}));
    });
    assert.equal(request.method,'post');
    assert.equal(request.url,'/public/blood-assistance/tracking');
    assert.deepEqual(JSON.parse(request.data),{credential});
    assert.equal(request.headers.get('Authorization'),undefined);
    assert.equal(input.value,'');
    assert.match(h.rootNode.textContent ?? '',/Awaiting hospital verification/);
    assert.ok(!h.rootNode.textContent?.includes(credential));
    assert.ok(!h.dom.window.location.href.includes(credential));
  } finally {
    globalThis.FormData = previous;
    await h.cleanup();
  }
});

test('hospital assistance keeps contact out of the queue and sends a revision with confirmed urgency', async () => {
  const h = await harness('/app/blood-assistance', '/src/pages/BloodAssistance.tsx', 'HospitalBloodAssistance');
  try {
    const {api} = await h.vite.ssrLoadModule('/src/services/api.ts');
    const summary = {
      id:'test-request',city:'Synthetic city',bloodGroup:'O_POSITIVE',component:'RBC',units:1,
      state:'PENDING_VERIFICATION',reportedUrgency:'EMERGENCY',revision:1,
      submittedAt:'2026-12-03T08:00:00Z',decidedAt:null,
    };
    const calls: any[] = [];
    api.defaults.adapter = async config => {
      calls.push(config);
      const data = config.method==='post' ? {id:'REQ-12345678'}
        : config.url.endsWith('/participation') ? {participating:true}
        : config.url.endsWith('/test-request') ? {request:summary,representativeName:'Synthetic contact',callbackNumber:'+12025550123'}
        : {content:[summary],totalElements:1,page:0,size:20};
      return {status:200,statusText:'OK',headers:{},config,data};
    };
    await h.mount();
    const click = async (name: string) => {
      const button = Array.from(h.rootNode.querySelectorAll('button')).find(b => b.textContent === name);
      assert.ok(button, name);
      await act(async () => button.click());
    };
    assert.ok(!h.rootNode.textContent?.includes('Synthetic contact'));
    await click('Review details');
    assert.match(h.rootNode.textContent ?? '',/Synthetic contact/);
    assert.ok(h.rootNode.querySelector('select[aria-label="Reported urgency"]'));
    await click('Approve');
    assert.ok(h.rootNode.querySelector('select[aria-label="Confirmed urgency"]'));
    const form = h.rootNode.querySelector('form')!;
    await act(async () => form.dispatchEvent(new h.dom.window.Event('submit',{bubbles:true,cancelable:true})));
    const decision = calls.find(config => config.method==='post');
    assert.equal(decision.url,'/hospitals/me/blood-assistance/test-request/approve');
    assert.deepEqual(JSON.parse(decision.data),{bloodGroup:'O_POSITIVE',component:'RBC',units:1,urgency:'ROUTINE',expectedRevision:1});
    assert.match(h.rootNode.textContent ?? '',/REQ-12345678/);
    assert.ok(!h.rootNode.textContent?.includes('Synthetic contact'));
  } finally {
    await h.cleanup();
  }
});
test('shared dialog wraps focus across enabled controls and restores focus on close', async () => {
  const h = await harness('/', '/src/components/ui.tsx', 'Modal');
  const trigger = h.dom.window.document.createElement('button');
  trigger.textContent = 'Open test dialog';
  h.dom.window.document.body.appendChild(trigger);
  trigger.focus();
  let closed = 0;
  const props = {
    open: true, title: 'Keyboard check', onClose: () => { closed++; },
    children: React.createElement(React.Fragment, null,
      React.createElement('input', { 'aria-label': 'Synthetic note' }),
      React.createElement('button', { disabled: true }, 'Unavailable')
    )
  };
  try {
    await h.mount(props);
    const dialog = h.rootNode.querySelector<HTMLElement>('[role="dialog"]')!;
    const first = dialog.querySelector('button')!;
    const last = dialog.querySelector('input')!;
    assert.equal(document.activeElement, dialog);
    const key = (target: HTMLElement, key: string, shiftKey = false) =>
      target.dispatchEvent(new h.dom.window.KeyboardEvent('keydown', { key, shiftKey, bubbles: true, cancelable: true }));
    key(dialog, 'Tab', true);
    assert.equal(document.activeElement, last);
    key(last, 'Tab');
    assert.equal(document.activeElement, first);
    last.focus();
    await h.mount({ ...props, onClose: () => { closed += 2; } });
    assert.equal(document.activeElement, last);
    key(last, 'Escape');
    assert.equal(closed, 2);
    await h.mount({ ...props, open: false });
    assert.equal(document.activeElement, trigger);
  } finally {
    await h.cleanup();
  }
});

test('Synthetic intelligence clears stale results on service failure and retries', async () => {
  const h = await harness('/app/admin/ai', '/src/pages/AiIntelligencePanel.tsx', 'default');
  const { api } = await h.vite.ssrLoadModule('/src/services/api.ts');
  const originalGet = api.get;
  const originalPost = api.post;
  const envelope = { apiVersion: 'v1', fixture: 'synthetic-v1', synthetic: true,
    productionReady: false, clinicalReviewRequired: true };
  const requests: string[] = [];
  let available = true;
  api.get = async (path: string) => path === '/admin/ai/intelligence/status'
    ? { data: { state: 'ready', retryable: false } }
    : { data: { ...envelope, data: { modelActivated: false } } };
  api.post = async (path: string) => {
    requests.push(path);
    if (!available) throw { response: { status: 503 } };
    return { data: { ...envelope, data: { assessments: [{
      cityKey: 'BHOPAL', bloodGroup: 'O_POSITIVE', component: 'RBC', weekStart: '2025-07-07',
      risk: 'HIGH', forecastUnits: 12, usableUnits: 4, shortageUnits: 8,
    }] } } };
  };
  try {
    await h.mount();
    await settle();
    assert.match(h.rootNode.textContent ?? '', /BHOPAL/);
    assert.match(h.rootNode.textContent ?? '', /Model activation is disabled/);
    available = false;
    const inventory = [...h.rootNode.querySelectorAll('button')]
      .find(button => button.textContent === 'Inventory and expiry')!;
    await act(async () => inventory.click());
    await settle();
    assert.doesNotMatch(h.rootNode.textContent ?? '', /BHOPAL/);
    assert.match(h.rootNode.querySelector('[role="alert"]')?.textContent ?? '', /unavailable/);
    available = true;
    const retry = [...h.rootNode.querySelectorAll('button')].find(button => button.textContent === 'Retry')!;
    await act(async () => retry.click());
    await settle();
    assert.match(h.rootNode.textContent ?? '', /BHOPAL/);
    assert.deepEqual(requests, [
      '/admin/ai/intelligence/shortage/assess',
      '/admin/ai/intelligence/inventory/assess',
      '/admin/ai/intelligence/inventory/assess',
    ]);
  } finally {
    api.get = originalGet;
    api.post = originalPost;
    await h.cleanup();
  }
});
