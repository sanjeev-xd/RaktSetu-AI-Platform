import test from 'node:test';
import assert from 'node:assert/strict';
import {loginReadiness,checkHealth} from '../src/services/loginReadiness.ts';
import {createServer} from 'node:http';

test('warmup and submit share retries and cache a successful check', async () => {
  let calls = 0;
  const delays:number[] = [];
  const gate = loginReadiness(async () => ++calls < 3 ? 'retry' : 'ready', async ms=>{delays.push(ms)});
  const first = gate.ready();
  assert.equal(first,gate.ready());
  assert.equal(await first,true);
  assert.deepEqual(delays,[2000,4000]);
  assert.equal(await gate.ready(),true);
  assert.equal(calls,3);
  gate.invalidate();
  await gate.ready();
  assert.equal(calls,4);
});

test('persistent outage stops without background polling', async () => {
  let calls=0;
  const gate=loginReadiness(async()=>{calls++;return 'retry'},async()=>{});
  assert.equal(await gate.ready(),false);
  assert.equal(calls,9);
});

test('leaving login cancels queued work even if the server then responds',async()=>{
  const gate=loginReadiness(async()=> 'ready');
  const pending=gate.ready();
  gate.dispose();
  assert.equal(await pending,false);
  assert.equal(await gate.ready(),false);
});

test('an aborted probe does not start another request',async()=>{
  let calls=0;
  const gate=loginReadiness(async()=>{calls++;return 'retry'},async()=>gate.dispose());
  assert.equal(await gate.ready(),false);
  assert.equal(calls,1);
});

test('only a healthy GET allows login, never retry a 401 or accept a proxy HTML page',async()=>{
  let status=502,body='down';
  const requests:string[]=[];
  const server=createServer((q,s)=>{
    requests.push([q.method,q.url,q.headers.authorization,q.headers.cookie].join(' '));
    s.writeHead(status);s.end(body);
  });
  await new Promise<void>(resolve=>server.listen(0,'127.0.0.1',resolve));
  try {
    const addr=server.address() as {port:number};
    const check=()=>checkHealth('http://127.0.0.1:'+addr.port+'/api',new AbortController().signal);
    assert.equal(await check(),'retry');
    status=401;assert.equal(await check(),'stop');
    status=200;body='<html></html>';assert.equal(await check(),'stop');
    body='{"status":"UP"}';assert.equal(await check(),'ready');
    assert.deepEqual(requests,Array(4).fill('GET /api/health  '));
  } finally {server.close()}
});
