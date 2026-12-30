type Result = 'ready' | 'retry' | 'stop';

type Report = (code: string) => void;
export function checkHealth(baseURL: string, signal: AbortSignal, report?: Report) {
  return requestHealth(new URL(baseURL.replace(/\/$/, '') + '/health'), signal, report);
}

// This same-origin rewrite is only a wake-up hint. Never authenticate through it.
export function wakeViaSite(site: string, signal: AbortSignal, report?: Report) {
  return requestHealth(new URL('/wake-api', site), signal, report);
}

async function requestHealth(url: URL, signal: AbortSignal, report?: Report): Promise<Result> {
  try {
    // No auth interceptor, saved token or credentials on this read-only probe.
    url.searchParams.set('ready', String(Date.now()));
    const response = await fetch(url, {
      signal, cache: 'no-store', credentials: 'omit', redirect: 'error', referrerPolicy: 'no-referrer',
      headers: { Accept: 'application/json' },
    });
    if (signal.aborted) return 'stop';
    if (response.status === 200) {
      const body = await response.json().catch(() => null);
      if (signal.aborted) return 'stop';
      if (body?.status === 'UP') {
        report?.('UP');
        return 'ready';
      }
      report?.('INVALID-RESPONSE');
      return 'retry';
    }
    report?.('HTTP-' + response.status);
    // A proxy may serve a temporary HTML page before the application starts.
    // Only the JSON UP above is proof of readiness.
    if (response.status >= 500 || response.status === 408 ||
        (response.status >= 200 && response.status < 300)) return 'retry';
    return 'stop';
  } catch {
    if (!signal.aborted) report?.('NETWORK');
    return signal.aborted ? 'stop' : 'retry';
  }
}

function pause(ms: number, signal: AbortSignal) {
  return new Promise<void>(resolve => {
    function finish() {
      clearTimeout(timer);
      signal.removeEventListener('abort', finish);
      resolve();
    }
    const timer = setTimeout(finish, ms);
    signal.addEventListener('abort', finish, {once:true});
  });
}

// One finite warm-up per login page. A submit joins any check already running.
export function loginReadiness(probe: (signal: AbortSignal) => Promise<Result>, wait = pause,
  wake?: (signal: AbortSignal) => Promise<Result>, onStart?: () => void) {
  const controller = new AbortController();
  const {signal} = controller;
  let pending: Promise<boolean> | undefined;
  let readyUntil = 0;

  // A proxy can hold the original connection after another instance is ready.
  // Send a bounded sequence of fresh GETs only while that request is stuck.
  async function followUp(signal: AbortSignal) {
    for (const delay of [25000, 20000, 20000, 20000, 20000, 20000]) {
      await pause(delay, signal);
      if (signal.aborted) return false;
      const bounded = new AbortController();
      const cancel = () => bounded.abort();
      signal.addEventListener('abort', cancel, {once:true});
      const timer = setTimeout(cancel, 30000);
      let result: Result;
      try {
        result = await probe(bounded.signal);
      } finally {
        clearTimeout(timer);
        signal.removeEventListener('abort', cancel);
      }
      if (signal.aborted) return false;
      if (bounded.signal.aborted) continue;
      if (result === 'ready') return true;
      if (result === 'stop') return false;
    }
    return false;
  }

  async function run() {
    onStart?.();
    // Allow one slow request to complete across a cold boot. Bound the entire
    // run separately, including backoff, even on a persistently down server.
    const deadline = Date.now() + 180000;
    const attempt = new AbortController();
    const cancel = () => attempt.abort();
    signal.addEventListener('abort', cancel, {once:true});
    const timer = setTimeout(cancel, 180000);
    // At most one extra route per run, even if the direct endpoint keeps failing.
    let sent = false;
    const fallback = () => {
      if (!wake || sent || attempt.signal.aborted) return;
      sent = true;
      void wake(attempt.signal).catch(() => undefined);
    };
    const slow = setTimeout(fallback, 10000);
    try {
      for (const delay of [0, 2000, 4000, 8000, 12000, 15000, 20000, 20000, 20000, 20000, 20000, 20000, 15000]) {
        if (delay) await wait(delay, attempt.signal);
        if (attempt.signal.aborted || Date.now() >= deadline) return false;
        const check = new AbortController();
        const stopCheck = () => check.abort();
        attempt.signal.addEventListener('abort', stopCheck, {once:true});
        let result: Result;
        try {
          const primary = probe(check.signal);
          const fresh = followUp(check.signal).then(ok => ok ? 'ready' as const : primary);
          result = await Promise.race([primary, fresh]);
        } finally {
          stopCheck();
          attempt.signal.removeEventListener('abort', stopCheck);
        }
        if (attempt.signal.aborted || Date.now() >= deadline || result === 'stop') return false;
        if (result === 'ready') {
          readyUntil = Date.now() + 30000;
          return true;
        }
        fallback();
      }
      return false;
    } finally {
      clearTimeout(slow);
      clearTimeout(timer);
      cancel();
      signal.removeEventListener('abort', cancel);
    }
  }

  return {
    ready() {
      if (signal.aborted) return Promise.resolve(false);
      if (Date.now() < readyUntil) return Promise.resolve(true);
      return pending ??= run().finally(() => { pending = undefined; });
    },
    invalidate() { readyUntil = 0; },
    dispose() { controller.abort(); },
  };
}

// A page-open check can already be close to its deadline when the user submits.
// Never let a stale, failed or cancelled check release a credential request.
export async function confirmLoginReady(gate: ReturnType<typeof loginReadiness>) {
  const started = Date.now();
  if (await gate.ready()) return true;
  if (Date.now() - started >= 15000) return false;
  gate.invalidate();
  return gate.ready();
}
