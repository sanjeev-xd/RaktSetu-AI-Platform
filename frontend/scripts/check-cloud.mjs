// Run from frontend after build:cloud. Bind only to loopback.
import { preview } from 'vite';
import { readFile, readdir } from 'node:fs/promises';
import { resolve } from 'node:path';
import assert from 'node:assert/strict';

const outDir = resolve(process.argv[2] ?? 'dist');
const expected = process.env.VITE_API_BASE_URL;
assert.ok(expected, 'Supply the public backend API root used at build time');
const source = await readFile('src/App.tsx', 'utf8');
const routes = new Set([...source.matchAll(/path="([^"]+)"/g)].map(([, path]) =>
  path === '/app/*' ? '/app' : path.startsWith('/') ? path : '/app/' + path));
assert.ok(routes.has('/app/models') && routes.has('/login'));
const site = await preview({configFile:false, build:{outDir},
  preview:{host:'127.0.0.1', port:0, open:false}});
try {
  const base = 'http://127.0.0.1:' + site.httpServer.address().port;
  const html = await readFile(resolve(outDir,'index.html'),'utf8');
  assert.ok(html.includes('service-wait'));
  for (const route of routes) {
    const response = await fetch(base+route, {headers:{Accept:'text/html'}, redirect:'error'});
    assert.equal(response.status,200,route);
    assert.equal(await response.text(),html,route);
  }
  const files = await readdir(resolve(outDir,'assets'));
  let configured = false;
  for (const name of files) {
    const response = await fetch(base+'/assets/'+name);
    assert.equal(response.status,200,name);
    assert.doesNotMatch(response.headers.get('content-type'),/text\/html/);
    const body = await response.text();
    if (name.endsWith('.js')) {
      configured ||= body.includes(expected);
      assert.doesNotMatch(body,/localhost:1477|127\.0\.0\.1:1477|RAKTSETU_AI_SERVICE_TOKEN|JWT_SECRET_BASE64/);
    }
  }
  assert.ok(configured,'API root missing from bundle');
  console.log('Passed SPA delivery for',routes.size,'routes and',files.length,'assets');
} finally {
  await site.close();
}
