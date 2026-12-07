import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';

const {address, web, base, password, accounts, persistentStage} = JSON.parse(readFileSync(0, 'utf8'));
const targets = await (await fetch(address + '/json/list')).json();
const socket = new WebSocket(targets.find(target => target.type === 'page').webSocketDebuggerUrl);
await new Promise((resolve, reject) => {
  socket.addEventListener('open', resolve, {once: true});
  socket.addEventListener('error', reject, {once: true});
});

let nextId = 0;
const pending = new Map();
const serverErrors = new Set();
socket.addEventListener('message', ({data}) => {
  const message = JSON.parse(data);
  if (message.method === 'Network.responseReceived') {
    const {url, status} = message.params.response;
    const pathname = new URL(url).pathname;
    if (pathname.startsWith('/api/') && status >= 500) serverErrors.add(`${status} ${pathname}`);
  }
  const handler = pending.get(message.id);
  if (handler) {
    pending.delete(message.id);
    if (message.error) handler.reject(new Error(message.error.message));
    else handler.resolve(message.result);
  }
});

async function cdp(method, params) {
  const id = ++nextId;
  return new Promise((resolve, reject) => {
    pending.set(id, {resolve, reject});
    socket.send(JSON.stringify({id, method, params}));
  });
}

async function evaluate(expression) {
  const result = await cdp('Runtime.evaluate', {expression, returnByValue: true});
  if (result.exceptionDetails) throw new Error(`Browser evaluation failed (${result.exceptionDetails.exception?.className ?? 'unknown error'})`);
  return result.result.value;
}

async function waitFor(expression, message) {
  for (let attempt = 0; attempt < 100; attempt++) {
    if (await evaluate(expression)) return;
    await new Promise(resolve => setTimeout(resolve, 100));
  }
  throw new Error(message);
}

async function visit(path) {
  await cdp('Page.navigate', {url: web + path});
  await waitFor(`location.pathname === ${JSON.stringify(path)} && document.readyState === 'complete'`, path);
}

async function logIn(email) {
  await cdp('Storage.clearDataForOrigin', {origin: web, storageTypes: 'all'});
  await visit('/login');
  await waitFor("document.querySelector('input[type=password]') !== null", 'login form');
  await evaluate(`(() => {
    const form = document.querySelector('input[type=password]').form;
    const set = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set;
    for (const [selector,value] of [['input[type=email]', ${JSON.stringify(email)}],
                                    ['input[type=password]', ${JSON.stringify(password)}]]) {
      const control = form.querySelector(selector);
      set.call(control, value);
      control.dispatchEvent(new Event('input', {bubbles:true}));
    }
    form.requestSubmit();
  })()`);
  await waitFor("location.pathname === '/app' && !!document.querySelector('nav[aria-label=Main]')", 'dashboard login');
}

async function text(content) {
  await waitFor(`document.body.innerText.includes(${JSON.stringify(content)})`, content);
}


async function typeInto(selector, value) {
  await evaluate(`(() => {
    const input = document.querySelector(${JSON.stringify(selector)});
    if (input.readOnly || input.disabled) throw new Error('Field is not editable');
    input.focus();
    input.select();
  })()`);
  await cdp('Input.insertText', {text: value});
  assert.equal(await evaluate(`document.querySelector(${JSON.stringify(selector)}).value`), value);
}

async function clickButton(label) {
  await evaluate(`Array.from(document.querySelectorAll('button')).find(button =>
    button.textContent.trim() === ${JSON.stringify(label)} && !button.disabled).click()`);
}

async function registerInBrowser(kind, name, email, phone) {
  await cdp('Storage.clearDataForOrigin', {origin: web, storageTypes: 'all'});
  await visit('/register');
  await text('Create your account');
  await clickButton(kind);
  assert.equal(await evaluate("document.querySelector('form').textContent.includes('Blood group')"), false);
  assert.equal(await evaluate("document.querySelector('form').textContent.includes('City')"), false);
  await typeInto('form input:not([type])', name);
  await typeInto('form input[type=tel]', phone);
  await typeInto('form input[type=email]', email);
  await typeInto('form input[type=password]', password);
  await clickButton('Create account');
  await waitFor("location.pathname === '/login'", 'register redirect');
  await logIn(email);
}

async function approveFromAdmin(name) {
  const session = await evaluate(`Object.fromEntries(['raktsetu.role','raktsetu.accessToken'].map(key => [key, localStorage.getItem(key)]))`);
  await logIn(accounts.admin);
  await visit('/app/verify');
  await text(name);
  await evaluate(`Array.from(document.querySelectorAll('article')).find(card =>
    card.querySelector('h2').textContent.includes(${JSON.stringify(name)}))
    .querySelector('button').click()`);
  await waitFor(`!Array.from(document.querySelectorAll('article h2')).some(title =>
    title.textContent.includes(${JSON.stringify(name)}))`, 'approved profile leaves pending queue');
  await evaluate(`Object.entries(${JSON.stringify(session)}).forEach(([key,value]) => localStorage.setItem(key,value))`);
  await visit('/app/profile');
}

async function organizationOnboarding(kind, suffix, blockedPath, endpoint, payload) {
  const name = 'Browser Onboarding ' + kind;
  const email = `onboarding-${suffix}@fresh.example`;
  const phone = '+9100000000' + suffix;
  await registerInBrowser(kind, name, email, phone);
  await text('Set up your profile');
  assert.equal(await evaluate("document.body.innerText.includes('Pending verification')"), false);
  await visit(blockedPath);
  await text('Set up your profile');
  await visit('/app/profile');
  await text('Profile setup required');
  await text(email);
  await text(phone);
  await waitFor("!!document.querySelector('input[name=name]')", 'profile fields');
  assert.equal(await evaluate("document.querySelector('input[name=name]').value"), name);
  await clickButton('Create profile');
  assert.equal(await evaluate("document.querySelector('form').checkValidity()"), false);
  await typeInto('input[name=registrationNumber]', 'BROWSER-' + suffix);
  await typeInto('input[name=address]', '17 Synthetic Road');
  await typeInto('input[name=city]', 'Bhopal');
  await typeInto('input[name=latitude]', '23.25');
  await typeInto('input[name=longitude]', '77.41');
  await clickButton('Create profile');
  await text('Pending verification');
  await visit('/app/profile');
  await waitFor("document.querySelector('input[name=address]')?.value === '17 Synthetic Road'", 'persisted address');
  await visit(blockedPath);
  await text('Pending verification');
  const status = await cdp('Runtime.evaluate', {expression: `fetch(${JSON.stringify(base + '/api' + endpoint)}, {
    method:'POST',headers:{'Content-Type':'application/json',Authorization:'Bearer '+localStorage.getItem('raktsetu.accessToken')},
    body:JSON.stringify(${JSON.stringify(payload)})}).then(response=>response.status)`, awaitPromise:true, returnByValue:true});
  assert.equal(status.result.value, 403);
  await approveFromAdmin(name);
  await text('Changes to organization details require another review.');
  await visit(blockedPath);
  await waitFor("!!document.querySelector('main h1')", 'approved operational page');
  await visit('/app/profile');
  await waitFor("!!document.querySelector('input[name=address]')", 'editable approved profile');
  await typeInto('input[name=address]', '19 Updated Synthetic Road');
  await clickButton('Save profile');
  await text('Pending verification');
  await visit('/app/profile');
  await waitFor("document.querySelector('input[name=address]')?.value === '19 Updated Synthetic Road'", 'persisted update');
  await approveFromAdmin(name);
  await text('Changes to organization details require another review.');
}

async function donorOnboarding() {
  const name = 'Browser Onboarding Donor';
  await registerInBrowser('Donor', name, 'onboarding-donor@fresh.example', '+910000000033');
  await text('Create your donor profile');
  await visit('/app/profile');
  await text('Complete these details');
  assert.equal(await evaluate("document.body.innerText.includes('Not Found')"), false);
  await evaluate(`(() => {
    const field = document.querySelector('input[type=date]');
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,'value').set.call(field,'1995-05-15');
    field.dispatchEvent(new Event('input',{bubbles:true}));
    field.dispatchEvent(new Event('change',{bubbles:true}));
  })()`);
  await typeInto('main .card input[required]', 'Bhopal');
  await clickButton('Create profile');
  await text('Verification status: PENDING');
  await approveFromAdmin(name);
  await text('Approved donor profile');
}

async function persistentCheck() {
  const bank = 'onboarding-32@fresh.example';
  const hospital = 'onboarding-31@fresh.example';
  const donor = 'onboarding-donor@fresh.example';
  if (persistentStage === 'create') {
    await logIn(accounts.admin);
    await text('Admin overview');
    await organizationOnboarding('Hospital', '31', '/app/new', '/requests', {
      group:'O_NEGATIVE',component:'RBC',units:1,urgency:'ROUTINE',hospital:'Browser Onboarding Hospital',city:'Bhopal',
    });
    await organizationOnboarding('Blood Bank', '32', '/app/inventory', '/blood-banks/me/inventory', {
      bloodGroup:'O_NEGATIVE',component:'RBC',availableUnits:1,expiryDate:new Date().toISOString().slice(0,10),
    });
    await donorOnboarding();
    await logIn(bank);
    await visit('/app/inventory');
    await text('No inventory batches');
    await typeInto('input[aria-label="Available units"]', '8');
    await clickButton('Add batch');
    await waitFor("document.querySelector('tbody input')?.value === '8'", 'stored inventory');
    await visit('/app/donor-donations');
    await text('No donation intake was recorded');
    await typeInto('input[name="units"]', '4');
    await clickButton('Record intake');
    await text('4 units recorded');
    await logIn(hospital);
    await visit('/app/new');
    for (const step of ['Blood requirement', 'Urgency', 'Location']) {
      await text(step);
      await clickButton('Continue');
    }
    await text('Step 4 of 4');
    await clickButton('Create request');
    await waitFor("location.pathname === '/app/status'", 'hospital request created');
  }

  await logIn(accounts.admin);
  await text('Admin overview');
  await logIn(donor);
  await visit('/app/profile');
  await text('Approved donor profile');
  await logIn(hospital);
  await visit('/app/profile');
  await text('Changes to organization details require another review.');
  await visit('/app/active');
  await text('2 units');
  await logIn(bank);
  await visit('/app/profile');
  await text('Changes to organization details require another review.');
  await visit('/app/inventory');
  await waitFor("document.querySelector('tbody input')?.value === '8'", 'inventory after login');
  await visit('/app/analytics');
  await text('4 units recorded');
  await text('Forecasting is unavailable');
  assert.deepEqual([...serverErrors], [], 'Browser API requests returned server errors');
  console.log(`Persistent Edge ${persistentStage} phase passed.`);
}

async function freshCheck() {
  await organizationOnboarding('Hospital', '31', '/app/new', '/requests', {
    group:'O_NEGATIVE',component:'RBC',units:1,urgency:'ROUTINE',hospital:'Browser Onboarding Hospital',city:'Bhopal',
  });
  await organizationOnboarding('Blood Bank', '32', '/app/inventory', '/blood-banks/me/inventory', {
    bloodGroup:'O_NEGATIVE',component:'RBC',availableUnits:1,expiryDate:new Date().toISOString().slice(0,10),
  });
  await donorOnboarding();
  await cdp('Storage.clearDataForOrigin', {origin: web, storageTypes: 'all'});
  console.log('Edge onboarding passed typing, signup, prefill, validation, creation, persistence, approval, update, and operational access gates.');

  await visit('/find-blood');
  await text('Need blood?');
  await evaluate("Array.from(document.querySelectorAll('button')).find(button => button.textContent.trim() === 'Find blood').click()");
  await text('Matching blood bank inventory');
  await visit('/blood-assistance');
  await text('Request blood assistance');
  await waitFor("!!document.querySelector('select[required] option:nth-child(2)')", 'participating hospital');
  await evaluate(`(() => {
    const select = document.querySelector('select[required]');
    select.value = select.options[1].value;
    select.dispatchEvent(new Event('change', {bubbles: true}));
    document.querySelector('[name=representativeName]').value = 'Synthetic Audit';
    document.querySelector('[name=callbackNumber]').value = '+910000000021';
  })()`);
  await evaluate("document.querySelector('[name=representativeName]').form.requestSubmit()");
  await text('Submitted for hospital verification');
  const credential = await evaluate("document.querySelector('input[readonly]').value");
  await visit('/blood-assistance/track');
  await text('Track blood assistance');
  await evaluate(`(() => {
    const field = document.querySelector('[name=credential]');
    field.value = ${JSON.stringify(credential)};
    field.form.requestSubmit();
  })()`);
  await waitFor("document.querySelector('[role=status]')?.textContent.toLowerCase().includes('verification')", 'public tracking');
  let sidebarRoutes = 0;
  for (const role of ['donor', 'hospital', 'admin', 'owner']) {
    await logIn(accounts[role]);
    assert.ok(await evaluate("document.querySelector('nav[aria-label=Main]')?.innerText.includes('Dashboard')"));
    const links = await evaluate("Array.from(document.querySelectorAll('nav[aria-label=Main] a'), a => a.pathname)");
    for (const path of links.filter(path => path !== '/app')) {
      await evaluate(`document.querySelector('nav[aria-label=Main] a[href="${path}"]').click()`);
      await new Promise(resolve => setTimeout(resolve, 250));
      await waitFor(`location.pathname === ${JSON.stringify(path)} && !!document.querySelector('main h1')`, path);
      sidebarRoutes++;
    }
  }
  await visit('/app/analytics');
  await text('Blood bank analytics');
  await text('2 units recorded');
  await text('Forecasting is unavailable');
  assert.ok(await evaluate("Array.from(document.querySelectorAll('dt')).some(item => item.textContent === 'Units released' && item.nextElementSibling.textContent === '3')"));
  await visit('/app/donor-donations');
  await text('Donation intake');
  await waitFor("!!document.querySelector('[name=units]')", 'donation intake form');
  await evaluate(`(() => {
    const input = document.querySelector('[name=units]');
    input.value = '4';
    input.form.requestSubmit();
  })()`);
  await text('Donation intake recorded.');
  await text('6 units recorded');
  await logIn(accounts.other);
  await visit('/app/analytics');
  await text('No donation intake was recorded');
  assert.deepEqual([...serverErrors], [], 'Browser API requests returned server errors');
  console.log(`Edge passed public search, assistance submission and tracking, four role logins, ${sidebarRoutes} sidebar views, scoped analytics, and intake submission.`);
}

try {
  await cdp('Network.enable', {});
  await cdp('Emulation.setDeviceMetricsOverride', {width: 1440, height: 900, deviceScaleFactor: 1, mobile: false});
  if (persistentStage) await persistentCheck();
  else await freshCheck();
} finally {
  socket.close();
}
