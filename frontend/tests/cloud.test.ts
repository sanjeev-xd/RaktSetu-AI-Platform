import test from 'node:test';
import assert from 'node:assert/strict';
import axios, { AxiosError, AxiosHeaders } from 'axios';
import { validateCloudBuild, validatePilotBuild, isMockMode } from '../src/services/runtimeMode.ts';
import { monitorSlowRequests } from '../src/services/slowRequests.ts';
import { apiErrorMessage } from '../src/services/apiErrors.ts';
import { attachAuthInterceptors } from '../src/services/authInterceptors.ts';

const valid = { VITE_API_BASE_URL:'https://api.example.invalid/api', VITE_USE_MOCKS:'false' };

test('pilot rejects demo, mocks, development and public secrets', () => {
  const env = { ...valid, VITE_API_BASE_URL: 'https://pilot-test.onrender.com/api' };
  assert.equal(validatePilotBuild(env, true), env.VITE_API_BASE_URL);
  assert.throws(() => validatePilotBuild(env, false));
  for (const change of [
    {VITE_API_BASE_URL:'https://raktsetu-ai-platform.onrender.com/api'},
    {VITE_API_BASE_URL:'https://raktsetu-ai-2aoy.onrender.com/api'},
    {VITE_API_BASE_URL:'https://raktsetu-frontend-vnwf.onrender.com/api'},
    {VITE_USE_MOCKS:'true'}, {VITE_SECRET:'forbidden'}
  ]) assert.throws(() => validatePilotBuild({...env,...change}, true));
});

test('cloud build accepts only HTTPS API roots and production without mocks', () => {
  assert.equal(validateCloudBuild(valid,true),valid.VITE_API_BASE_URL);
  for (const value of ['', 'http://demo.test/api','https://a.test','https://a.test/api/',
    'https://user@a.test/api','https://a.test/api?x','https://a.localhost/api','https://127.0.0.1/api'])
    assert.throws(() => validateCloudBuild({...valid,VITE_API_BASE_URL:value},true));
  assert.throws(() => validateCloudBuild({...valid,VITE_USE_MOCKS:'true'},true));
  assert.throws(() => validateCloudBuild({...valid,VITE_SECRET:'forbidden'},true));
  assert.throws(() => validateCloudBuild(valid,false));
  assert.equal(isMockMode(true,'true'),false);
});

test('late writes retain their key, are not replayed and do not cause logout', async () => {
  let attempts=0;
  const states:boolean[]=[];
  const client=axios.create({adapter:async config=>{
    attempts++;
    assert.equal(config.headers.get('Idempotency-Key'),'demo-only');
    await new Promise(resolve=>setTimeout(resolve,20));
    throw new AxiosError('timeout','ECONNABORTED',config);
  }});
  monitorSlowRequests(client,v=>states.push(v),1);
  attachAuthInterceptors(client,()=>assert.fail('unexpected logout'));
  const send=()=>client.post('/requests',{}, {headers:{'Idempotency-Key':'demo-only'}});
  const results=await Promise.allSettled([send(),send()]);
  for(const result of results) {
    assert.equal(result.status,'rejected');
    assert.match(apiErrorMessage(result.reason),/before submitting again/);
  }
  assert.deepEqual(states,[true,false]);
  assert.equal(attempts,2);
});

test('login failure, expired session and gateway failure have distinct guidance',()=>{
  function message(status:number,url:string) {
    const config={headers:new AxiosHeaders(),url};
    return apiErrorMessage(new AxiosError('failed','ERR_BAD_RESPONSE',config,undefined,
      {config,status,statusText:'error',headers:{},data:{}}));
  }
  assert.match(message(401,'/auth/login'),/email and password/);
  assert.match(message(401,'/auth/me'),/session expired/);
  for (const code of [502,503,504]) assert.match(message(code,'/auth/me'),/starting/);
});
