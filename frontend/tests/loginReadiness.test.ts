import test from 'node:test';
import assert from 'node:assert/strict';
import {loginReadiness,checkHealth,confirmLoginReady,wakeViaSite} from '../src/services/loginReadiness.ts';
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
  assert.equal(calls,13);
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

test('only a healthy GET signals readiness, never retry a 401 or accept a proxy HTML page',async()=>{
  let status=502,body='down';
  const requests:string[]=[];
  const server=createServer((q,s)=>{
    requests.push([q.method,q.url?.split("?")[0],q.headers.authorization,q.headers.cookie].join(' '));
    s.writeHead(status);s.end(body);
  });
  await new Promise<void>(resolve=>server.listen(0,'127.0.0.1',resolve));
  try {
    const addr=server.address() as {port:number};
    const check=()=>checkHealth('http://127.0.0.1:'+addr.port+'/api',new AbortController().signal);
    assert.equal(await check(),'retry');
    status=401;assert.equal(await check(),'stop');
    status=200;body='<html></html>';assert.equal(await check(),'retry');
    body='{"status":"UP"}';assert.equal(await check(),'ready');
    assert.deepEqual(requests,Array(4).fill('GET /api/health  '));
  } finally {server.close()}
});

test('cold boot lasting 150 seconds survives the previous two-minute cutoff',async t=>{
  t.mock.timers.enable({apis:['Date','setTimeout'],now:1000});
  let calls=0;
  const gate=loginReadiness(async()=>{
    calls++;
    t.mock.timers.tick(calls===1?100000:48000);
    return calls===1?'retry':'ready';
  },async ms=>t.mock.timers.tick(ms));
  assert.equal(await gate.ready(),true);
  assert.equal(calls,2);
});

test('total timeout aborts an outstanding probe and manual retry still works',async t=>{
  t.mock.timers.enable({apis:['Date','setTimeout'],now:1000});
  let first=true;
  const gate=loginReadiness(async signal=>{
    if(!first) return 'ready';
    first=false;
    return new Promise(resolve=>signal.addEventListener('abort',()=>resolve('retry')));
  });
  const pending=gate.ready();
  t.mock.timers.tick(180000);
  assert.equal(await pending,false);
  assert.equal(await gate.ready(),true);
});

test('a fresh healthy connection releases a stuck wakeup and cancels remaining polls',async t=>{
  t.mock.timers.enable({apis:['Date','setTimeout'],now:1000});
  let calls=0, cancelled=false;
  const gate=loginReadiness(async signal=>{
    if(++calls===1) return new Promise(resolve=>signal.addEventListener('abort',()=>{
      cancelled=true;
      resolve('retry');
    }));
    return 'ready';
  });
  const pending=gate.ready();
  assert.equal(pending,gate.ready());
  t.mock.timers.tick(45000);
  assert.equal(await pending,true);
  assert.equal(cancelled,true);
  t.mock.timers.tick(200000);
  assert.equal(calls,2);
});

test('a failed check cannot release a login, even when the page warmup failed earlier', async()=>{
  const gate=loginReadiness(async()=> 'stop');
  assert.equal(await confirmLoginReady(gate),false);
  gate.dispose();
  assert.equal(await confirmLoginReady(gate),false);
});

test('submit gets a fresh check if it joins an expiring page warmup',async()=>{
  let first=true;
  const gate=loginReadiness(async()=>{
    if(first){first=false;return 'stop'}
    return 'ready';
  });
  void gate.ready();
  assert.equal(await confirmLoginReady(gate),true);
});

test('only a direct UP can release login, even when the fallback is healthy',async()=>{
  let wakes=0, starts=0;
  const gate=loginReadiness(async()=> 'retry',async()=>{},async()=>{
    wakes++;
    return 'ready';
  },()=>starts++);
  assert.equal(await gate.ready(),false);
  assert.equal(wakes,1);
  assert.equal(starts,1);
});

test('slow wake is shared, bounded and cancelled when leaving login',async t=>{
  t.mock.timers.enable({apis:['Date','setTimeout'],now:1000});
  let wakes=0, cancelled=false;
  const gate=loginReadiness(signal=>new Promise(resolve=>{
    signal.addEventListener('abort',()=>resolve('stop'));
  }),undefined,signal=>new Promise(resolve=>{
    wakes++;
    signal.addEventListener('abort',()=>{cancelled=true;resolve('stop')});
  }));
  const first=gate.ready();
  assert.equal(first,gate.ready());
  t.mock.timers.tick(9999);
  assert.equal(wakes,0);
  t.mock.timers.tick(1);
  assert.equal(wakes,1);
  gate.dispose();
  assert.equal(await first,false);
  assert.equal(cancelled,true);
});

test('fallback sends an anonymous health GET and diagnoses an invalid rewrite',async t=>{
  const codes:string[]=[];
  t.mock.method(globalThis,'fetch',async(url:URL,options:RequestInit)=>{
    assert.equal(url.href.split('?')[0],'https://site.example/wake-api');
    assert.deepEqual([...url.searchParams.keys()],['ready']);
    assert.equal(options.method??'GET','GET');
    assert.equal(options.credentials,'omit');
    assert.equal(options.referrerPolicy,'no-referrer');
    assert.equal(options.redirect,'error');
    assert.deepEqual(options.headers,{Accept:'application/json'});
    return new Response('<html>SPA</html>');
  });
  assert.equal(await wakeViaSite('https://site.example',new AbortController().signal,c=>codes.push(c)),'retry');
  assert.deepEqual(codes,['INVALID-RESPONSE']);
});

test('diagnostics contain only status codes, never a response body',async t=>{
  const codes:string[]=[];
  t.mock.method(globalThis,'fetch',async()=>new Response('private detail',{status:502}));
  assert.equal(await checkHealth('https://api.example/api',new AbortController().signal,c=>codes.push(c)),'retry');
  assert.deepEqual(codes,['HTTP-502']);
});
