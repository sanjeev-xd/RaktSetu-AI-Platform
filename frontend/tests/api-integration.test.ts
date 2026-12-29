import test from 'node:test';
import assert from 'node:assert/strict';
import axios, { AxiosHeaders, AxiosError } from 'axios';
import { attachAuthInterceptors } from '../src/services/authInterceptors.ts';
import { fromBackendHistoryItem, fromBackendRequest, toBackendRequest } from '../src/services/requestMapping.ts';
import { clearAuthSession, getAccessToken, getStoredRole, saveAuthSession, memorySession } from '../src/services/authSession.ts';

test('pilot session is confined to one page lifetime and clears on logout', () => {
  const active = memorySession();
  active.setItem('token', 'fixture');
  assert.equal(active.getItem('token'), 'fixture');
  assert.equal(memorySession().getItem('token'), null);
  active.removeItem('token');
  assert.equal(active.getItem('token'), null);
});
import { apiErrorMessage } from '../src/services/apiErrors.ts';
import { mapMatch, mapInventory, toAvailabilityParams, toInventoryPayload } from '../src/services/inventoryMapping.ts';
import { donorGroupLabel, donorRequestLabel } from '../src/services/donorMapping.ts';
import { mapNotification } from '../src/services/notificationMapping.ts';
import { adminQuery } from '../src/services/adminMapping.ts';
import { createAdminService } from '../src/services/adminService.ts';

function useMemoryStorage() {
  const values = new Map();
  globalThis.localStorage = {
    getItem: (key) => values.get(key) ?? null,
    setItem: (key, value) => values.set(key, String(value)),
    removeItem: (key) => values.delete(key),
    clear: () => values.clear(),
    key: (index) => [...values.keys()][index] ?? null,
    get length() { return values.size; },
  };
}

test('stores a real access token and clears it at logout', () => {
  useMemoryStorage();
  saveAuthSession('signed.jwt.value', 'hospital');
  assert.equal(getAccessToken(), 'signed.jwt.value');
  assert.equal(getStoredRole(), 'hospital');
  assert.throws(() => saveAuthSession('demo', 'hospital'), /valid access token/);
  clearAuthSession();
  assert.equal(getAccessToken(), null);
  assert.equal(getStoredRole(), null);
});

test('attaches bearer access tokens to API requests', async () => {
  useMemoryStorage();
  saveAuthSession('signed.jwt.value', 'hospital');
  let authorization = '';
  const client = axios.create({ adapter: async (config) => {
    authorization = String(config.headers.Authorization ?? '');
    return { data: { ok: true }, status: 200, statusText: 'OK', headers: new AxiosHeaders(), config };
  } });
  attachAuthInterceptors(client);
  await client.get('/protected');
  assert.equal(authorization, 'Bearer signed.jwt.value');
});

test('clears an expired session and rejects the original request', async () => {
  useMemoryStorage();
  saveAuthSession('expired.jwt.value', 'hospital');
  let redirected = false;
  const client = axios.create({ adapter: async (config) => {
    throw new AxiosError('Expired', 'ERR_BAD_REQUEST', config, undefined, {
      data: { detail: 'expired' }, status: 401, statusText: 'Unauthorized', headers: new AxiosHeaders(), config,
    });
  } });
  attachAuthInterceptors(client, () => { redirected = true; });
  await assert.rejects(client.get('/requests'));
  assert.equal(getAccessToken(), null);
  assert.equal(redirected, true);
});

test('maps blood groups and enums to the backend contract', () => {
  const pairs = [['O+', 'O_POSITIVE'], ['O-', 'O_NEGATIVE'], ['A+', 'A_POSITIVE'], ['A-', 'A_NEGATIVE'], ['B+', 'B_POSITIVE'], ['B-', 'B_NEGATIVE'], ['AB+', 'AB_POSITIVE'], ['AB-', 'AB_NEGATIVE']];
  for (const [frontend, backend] of pairs) {
    const mapped = toBackendRequest({ group: frontend, component: 'RBC', units: 1, urgency: 'NORMAL', hospital: 'Hospital', city: 'Pune' });
    assert.equal(mapped.group, backend);
    assert.equal(mapped.urgency, 'ROUTINE');
  }
  assert.equal(toBackendRequest({ group: 'O-', component: 'Plasma', units: 1, urgency: 'URGENT', hospital: 'H', city: 'C' }).component, 'PLASMA');
  assert.equal(toBackendRequest({ group: 'O-', component: 'Platelets', units: 1, urgency: 'CRITICAL', hospital: 'H', city: 'C' }).component, 'PLATELETS');
  assert.equal(toBackendRequest({ group: 'O-', component: 'RBC', units: 1, urgency: 'CRITICAL', hospital: 'H', city: 'C' }).urgency, 'EMERGENCY');
});

test('rejects unsupported components and nonpositive or fractional units', () => {
  assert.throws(() => toBackendRequest({ group: 'O-', component: 'Other', units: 1, urgency: 'URGENT', hospital: 'H', city: 'C' }), /Unsupported blood component/);
  assert.throws(() => toBackendRequest({ group: 'O-', component: 'RBC', units: 0, urgency: 'URGENT', hospital: 'H', city: 'C' }), /positive whole number/);
  assert.throws(() => toBackendRequest({ group: 'O-', component: 'RBC', units: 1.5, urgency: 'URGENT', hospital: 'H', city: 'C' }), /positive whole number/);
});

test('converts API responses without losing ID, status, or timestamps', () => {
  const request = fromBackendRequest({ id: 'REQ-AB12CD34', group: 'AB_NEGATIVE', component: 'PLATELETS', units: 3, urgency: 'EMERGENCY', hospital: 'Actual Hospital', city: 'Bhopal', status: 'CREATED', createdAt: '2026-10-29T10:00:00Z', updatedAt: '2026-10-29T10:00:00Z' });
  assert.deepEqual(request, { id: 'REQ-AB12CD34', group: 'AB-', component: 'Platelets', units: 3, urgency: 'CRITICAL', hospital: 'Actual Hospital', city: 'Bhopal', status: 'CREATED', createdAt: '2026-10-29T10:00:00Z', updatedAt: '2026-10-29T10:00:00Z' });
});

test('converts owned request history records from requestCode and preserves creation time', () => {
  const request = fromBackendHistoryItem({ requestCode: 'REQ-1234ABCD', group: 'B_POSITIVE', component: 'PLASMA', units: 4, urgency: 'ROUTINE', hospital: 'Central Hospital', city: 'Indore', status: 'CREATED', createdAt: '2026-10-29T10:15:00Z' });
  assert.equal(request.id, 'REQ-1234ABCD');
  assert.equal(request.group, 'B+');
  assert.equal(request.component, 'Plasma');
  assert.equal(request.urgency, 'NORMAL');
  assert.equal(request.status, 'CREATED');
  assert.equal(request.createdAt, '2026-10-29T10:15:00Z');
});

test('maps blood bank inventory payloads and matching results to the frontend contract', () => {
  const payload = toInventoryPayload({ bloodGroup: 'O-', component: 'Platelets', availableUnits: 0, expiryDate: '2027-01-20' });
  assert.deepEqual(payload, { bloodGroup: 'O_NEGATIVE', component: 'PLATELETS', availableUnits: 0, expiryDate: '2027-01-20' });
  assert.deepEqual(toAvailabilityParams({ group: 'AB+', component: 'Plasma', units: 2, city: 'Pune' }), {
    group: 'AB_POSITIVE', component: 'PLASMA', units: 2, city: 'Pune',
  });
  assert.equal(mapInventory({ id: 'inv-1', bloodGroup: 'B_POSITIVE', component: 'RBC', availableUnits: 5,
    expiryDate: '2027-02-01', createdAt: '2026-10-29T00:00:00Z', updatedAt: '2026-10-29T00:00:00Z' }).bloodGroup, 'B+');
  assert.deepEqual(mapMatch({ bloodBankProfileId: 'bank-1', name: 'Centre', city: 'Pune',
    bloodGroup: 'O_NEGATIVE', component: 'RBC', availableUnits: 2, requestedUnits: 3,
    canFulfill: false, nearestExpiryDate: '2027-02-01', distanceKm: 1.5 }), {
    bloodBankProfileId: 'bank-1', name: 'Centre', city: 'Pune', bloodGroup: 'O-', component: 'RBC',
    availableUnits: 2, requestedUnits: 3, canFulfill: false, nearestExpiryDate: '2027-02-01', distanceKm: 1.5,
  });
});

test('returns useful API validation and authorization errors', () => {
  const response = { status: 403, statusText: 'Forbidden', headers: {}, config: { headers: new AxiosHeaders() }, data: { detail: 'Hospital profile is not verified' } };
  const axiosError = AxiosError.from(new Error('Request failed'), 'ERR_BAD_REQUEST', undefined, undefined, response);
  assert.equal(apiErrorMessage(axiosError), 'Hospital profile is not verified');
  const genericForbidden = AxiosError.from(new Error('Forbidden'), 'ERR_BAD_REQUEST', undefined, undefined, { ...response, data: {} });
  assert.equal(apiErrorMessage(genericForbidden), 'You do not have permission to perform this action.');
  const validationError = AxiosError.from(new Error('Request failed'), 'ERR_BAD_REQUEST', undefined, undefined, { ...response, status: 400, data: {} });
  assert.match(apiErrorMessage(validationError), /check the request details/);
  assert.equal(apiErrorMessage(new Error('Local validation failed')), 'Local validation failed');
});

test('maps real donor blood-group and consent status values for the UI', () => {
  assert.equal(donorGroupLabel('AB_NEGATIVE'), 'AB-');
  assert.equal(donorGroupLabel('O_POSITIVE'), 'O+');
  assert.equal(donorRequestLabel('PENDING'), 'Pending');
  assert.equal(donorRequestLabel('ACCEPTED'), 'Accepted');
  assert.equal(donorRequestLabel('REJECTED'), 'Declined');
  assert.equal(donorRequestLabel('COMPLETED'), 'Completed');
});

test('maps persisted notification fields to title, body, time and read state', () => {
  const createdAt = '2026-10-30T10:00:00.000Z';
  assert.deepEqual(mapNotification({ id:'note-1', recipientUserId:'user-1', title:'Donor accepted',
    message:'A donor accepted your request.', type:'DONOR_ACCEPTED', relatedRequestId:'REQ-AB12CD34', read:false, createdAt }), {
    id:'note-1', title:'Donor accepted', text:'A donor accepted your request.',
    time:new Date(createdAt).toLocaleString(), unread:true, type:'DONOR_ACCEPTED',
    relatedRequestId:'REQ-AB12CD34', createdAt,
  });
});

test('builds safe admin API filters and omits blank query parameters', () => {
  assert.deepEqual(adminQuery({search:'  donor@example.org ',role:'DONOR',status:'',page:2,size:20,enabled:false}), {
    search:'donor@example.org',role:'DONOR',page:2,size:20,enabled:'false',
  });
});

test('admin service calls authenticated API routes with server-side filter parameters', async () => {
  const seen=[];
  const client=axios.create({adapter:async config=>{
    seen.push({method:config.method,url:config.url,params:config.params,data:config.data?JSON.parse(String(config.data)):undefined});
    return {data:{content:[],page:0,size:20,totalElements:0,totalPages:0},status:200,statusText:'OK',headers:new AxiosHeaders(),config};
  }});
  const service=createAdminService(client,false);
  await service.users({role:'HOSPITAL',status:'ACTIVE',search:' hospital ',page:1,size:20});
  await service.requests({group:'O_NEGATIVE',component:'RBC',urgency:'EMERGENCY',status:'FULFILLED',page:0});
  assert.deepEqual(seen.map(x=>x.url),['/admin/users','/admin/requests']);
  assert.deepEqual(seen[0].params,{role:'HOSPITAL',status:'ACTIVE',search:'hospital',page:1,size:20});
  assert.deepEqual(seen[1].params,{group:'O_NEGATIVE',component:'RBC',urgency:'EMERGENCY',status:'FULFILLED',page:0});
});

test('admin verification actions use the correct endpoint and include a rejection reason', async () => {
  const seen=[];
  const client=axios.create({adapter:async config=>{seen.push({method:config.method,url:config.url,data:config.data?JSON.parse(String(config.data)):undefined});return {data:{status:'REJECTED'},status:200,statusText:'OK',headers:new AxiosHeaders(),config};}});
  await createAdminService(client,false).decideVerification('BLOOD_BANK','profile-1','reject','Licence expired');
  assert.deepEqual(seen,[{method:'put',url:'/admin/blood-banks/profile-1/reject',data:{reason:'Licence expired'}}]);
});

test('donor approval and rejection send the revision from the reviewed record', async () => {
  const seen = [];
  const client = axios.create({adapter: async config => {
    seen.push({url: config.url, revision: config.params?.expectedRevision, data: config.data ? JSON.parse(String(config.data)) : undefined});
    return {data: {}, status: 200, statusText: 'OK', headers: new AxiosHeaders(), config};
  }});
  const service = createAdminService(client, false);
  await service.decideVerification('DONOR', 'profile-42', 'approve', undefined, 3);
  await service.decideVerification('DONOR', 'profile-42', 'reject', 'Please correct profile details', 5);
  assert.deepEqual(seen, [
    {url: '/admin/donors/profile-42/verify', revision: 3, data: undefined},
    {url: '/admin/donors/profile-42/reject', revision: 5, data: {reason: 'Please correct profile details'}},
  ]);
});

test('production builds never enable demo data, even with a stale mock flag', async () => {
  const { isMockMode } = await import('../src/services/runtimeMode.ts');
  assert.equal(isMockMode(true, 'true'), false);
  assert.equal(isMockMode(true, undefined), false);
});

test('development mock mode requires an explicit non-false setting', async () => {
  const { isMockMode } = await import('../src/services/runtimeMode.ts');
  assert.equal(isMockMode(false, 'true'), true);
  assert.equal(isMockMode(false, undefined), true);
  assert.equal(isMockMode(false, 'false'), false);
});


test('verification queue forwards all server filters and keeps organization decisions revision-free', async () => {
  const seen = [];
  const client = axios.create({adapter: async config => {
    seen.push({url: config.url, params: config.params, data: config.data ? JSON.parse(String(config.data)) : undefined});
    return {data: {}, status: 200, statusText: 'OK', headers: new AxiosHeaders(), config};
  }});
  const service = createAdminService(client, false);
  await service.verifications({type: 'DONOR', search: 'Rahul', status: 'PENDING', page: 0, size: 20});
  await service.decideVerification('HOSPITAL', 'h1', 'approve');
  await service.decideVerification('BLOOD_BANK', 'b1', 'reject', 'Licence expired');
  assert.deepEqual(seen, [
    {url: '/admin/verifications', params: {type: 'DONOR', search: 'Rahul', status: 'PENDING', page: 0, size: 20}, data: undefined},
    {url: '/admin/hospitals/h1/verify', params: undefined, data: undefined},
    {url: '/admin/blood-banks/b1/reject', params: undefined, data: {reason: 'Licence expired'}},
  ]);
});
test('a delayed 401 from the previous account cannot clear a newer session', async () => {
  useMemoryStorage();
  saveAuthSession('previous.jwt.value', 'donor');
  let redirected = false;
  let start!: () => void;
  let release!: () => void;
  const started = new Promise<void>(resolve => { start = resolve; });
  const delayed = new Promise<void>(resolve => { release = resolve; });
  const client = axios.create({adapter: async config => {
    start();
    await delayed;
    throw new AxiosError('Expired', 'ERR_BAD_REQUEST', config, undefined, {
      data: {}, status: 401, statusText: 'Unauthorized', headers: new AxiosHeaders(), config,
    });
  }});
  attachAuthInterceptors(client, () => { redirected = true; });
  const originalRequest = assert.rejects(client.get('/notifications'));
  await started;
  clearAuthSession();
  saveAuthSession('current.jwt.value', 'hospital');
  release();
  await originalRequest;
  assert.equal(getAccessToken(), 'current.jwt.value');
  assert.equal(getStoredRole(), 'hospital');
  assert.equal(redirected, false);
});
test('a successful response from an old session cannot restore protected data', async () => {
  useMemoryStorage();
  saveAuthSession('previous.jwt.value', 'donor');
  let start!: () => void;
  let release!: () => void;
  const started = new Promise<void>(resolve => { start = resolve; });
  const delayed = new Promise<void>(resolve => { release = resolve; });
  const client = axios.create({adapter: async config => {
    start();
    await delayed;
    return {data: {privateFixture: true}, status: 200, statusText: 'OK', headers: new AxiosHeaders(), config};
  }});
  attachAuthInterceptors(client);
  const result = assert.rejects(client.get('/notifications'), axios.isCancel);
  await started;
  clearAuthSession();
  saveAuthSession('current.jwt.value', 'hospital');
  release();
  await result;
  assert.equal(getAccessToken(), 'current.jwt.value');
});
