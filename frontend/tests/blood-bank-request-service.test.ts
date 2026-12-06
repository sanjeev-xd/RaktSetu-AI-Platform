import test from 'node:test';
import assert from 'node:assert/strict';
import axios, { AxiosHeaders } from 'axios';
import { createBloodBankRequestService, type BankRequestAssignment } from '../src/services/bloodBankRequestService.ts';
import { assignmentStatusText, decideAndApply } from '../src/services/assignmentUi.ts';
import { mockWorkflowEnabled, reconcileAssignmentsAfterConfirmedRelease } from '../src/services/bankPageUi.ts';

const assignment: BankRequestAssignment = {
  assignmentId: 'assign-1', requestCode: 'REQ/1001', hospitalName: 'Central Hospital', city: 'Pune',
  bloodGroup: 'O_NEGATIVE', component: 'RBC', units: 2, urgency: 'URGENT', status: 'PENDING',
  createdAt: '2026-11-27T10:00:00Z', respondedAt: null, closedAt: null, fulfilledAt: null,
};

test('blood bank assignment service uses the persisted endpoints and decision contract', async () => {
  const seen: Array<{ method?: string; url?: string; data?: unknown }> = [];
  const client = axios.create({ adapter: async config => {
    seen.push({ method: config.method, url: config.url, data: config.data ? JSON.parse(String(config.data)) : undefined });
    return { data: config.method === 'put' ? { ...assignment, status: 'ACCEPTED' } : [assignment], status: 200, statusText: 'OK', headers: new AxiosHeaders(), config };
  } });
  const service = createBloodBankRequestService(client);

  assert.deepEqual(await service.listForBank(), [assignment]);
  assert.deepEqual(await service.decide('assignment/1', 'ACCEPTED'), { ...assignment, status: 'ACCEPTED' });
  assert.deepEqual(await service.listForHospitalRequest('REQ/1001'), [assignment]);
  assert.deepEqual(seen, [
    { method: 'get', url: '/blood-banks/me/requests', data: undefined },
    { method: 'put', url: '/blood-banks/me/requests/assignment%2F1/decision', data: { decision: 'ACCEPTED' } },
    { method: 'get', url: '/requests/REQ%2F1001/bank-assignments', data: undefined },
  ]);
});

test('blood release uses the authenticated bank endpoint and returns the backend release contract', async () => {
  const release = {
    releaseId: 'release-1', requestCode: 'REQ-1001', assignmentId: 'assign-1', releasedUnits: 2,
    releasedAt: '2026-11-27T10:10:00Z',
    lines: [{ inventoryBatchId: 'batch-1', releasedUnits: 2 }],
  };
  const seen: Array<{ method?: string; url?: string; data?: unknown }> = [];
  const client = axios.create({ adapter: async config => {
    seen.push({ method: config.method, url: config.url, data: config.data ? JSON.parse(String(config.data)) : undefined });
    return { data: release, status: 200, statusText: 'OK', headers: new AxiosHeaders(), config };
  } });

  const result = await createBloodBankRequestService(client).confirmRelease('assignment/1');

  assert.deepEqual(result, release);
  assert.deepEqual(seen, [{
    method: 'post', url: '/blood-banks/me/requests/assignment%2F1/release', data: undefined,
  }]);
});

test('blood release service propagates API failure without fabricating a release', async () => {
  const failure = new Error('HTTP 409');
  const client = axios.create({ adapter: async () => { throw failure; } });
  await assert.rejects(createBloodBankRequestService(client).confirmRelease('assign-1'), error => error === failure);
});

test('release history uses the authenticated bank endpoint and preserves persisted batch details', async () => {
  const history = [{
    releaseId: 'release-1', requestCode: 'REQ-1001', hospitalName: 'Central Hospital', city: 'Pune',
    bloodGroup: 'O_NEGATIVE', component: 'RBC', releasedUnits: 3,
    releasedAt: '2026-11-28T10:10:00Z',
    lines: [
      { inventoryBatchId: 'batch-1', releasedUnits: 2 },
      { inventoryBatchId: 'batch-2', releasedUnits: 1 },
    ],
  }];
  const seen: Array<{ method?: string; url?: string }> = [];
  const client = axios.create({ adapter: async config => {
    seen.push({ method: config.method, url: config.url });
    return { data: history, status: 200, statusText: 'OK', headers: new AxiosHeaders(), config };
  } });

  const result = await createBloodBankRequestService(client).listReleaseHistoryForBank();

  assert.deepEqual(result, history);
  assert.deepEqual(seen, [{ method: 'get', url: '/blood-banks/me/releases' }]);
});

test('release history service propagates authorization and network errors', async () => {
  const failure = new Error('HTTP 403');
  const client = axios.create({ adapter: async () => { throw failure; } });
  await assert.rejects(createBloodBankRequestService(client).listReleaseHistoryForBank(), error => error === failure);
});

test('mock-only bank donation and public-request workflows are disabled in live mode', () => {
  assert.equal(mockWorkflowEnabled(false), false);
  assert.equal(mockWorkflowEnabled(true), true);
});

test('confirmed release reconciles only assignments for that request after refresh failure', () => {
  const accepted = { ...assignment, status: 'ACCEPTED' as const };
  const competing = { ...assignment, assignmentId: 'assign-2', status: 'PENDING' as const };
  const otherRequest = { ...assignment, assignmentId: 'assign-3', requestCode: 'REQ-OTHER' };
  const alreadyRejected = { ...assignment, assignmentId: 'assign-4', status: 'REJECTED' as const };
  const release = {
    releaseId: 'release-1', requestCode: assignment.requestCode, assignmentId: accepted.assignmentId,
    releasedUnits: 2, releasedAt: '2026-11-29T10:10:00Z', lines: [],
  };

  assert.deepEqual(reconcileAssignmentsAfterConfirmedRelease(
    [accepted, competing, otherRequest, alreadyRejected], release,
  ), [
    { ...accepted, status: 'FULFILLED', fulfilledAt: release.releasedAt },
    { ...competing, status: 'CLOSED_FULFILLED', closedAt: release.releasedAt },
    otherRequest,
    alreadyRejected,
  ]);
});

test('assignment UI presents acceptance as willingness without inventory allocation', () => {
  assert.deepEqual(assignmentStatusText('ACCEPTED'), {
    label: 'Accepted', detail: 'The bank is willing to fulfil this request. No inventory is reserved or deducted.',
  });
  assert.equal(assignmentStatusText('CLOSED_CANCELLED').label, 'Closed — request cancelled');
});

test('assignment UI applies server state only after a successful decision response', async () => {
  let state = [assignment];
  const updated = { ...assignment, status: 'ACCEPTED' as const, respondedAt: '2026-11-27T10:05:00Z' };
  await decideAndApply(async () => updated, saved => { state = state.map(row => row.assignmentId === saved.assignmentId ? saved : row); });
  assert.deepEqual(state, [updated]);

  const beforeFailure = state;
  let applied = false;
  await assert.rejects(decideAndApply(async () => { throw new Error('HTTP 503'); }, () => { applied = true; }));
  assert.equal(applied, false);
  assert.deepEqual(state, beforeFailure);
});
