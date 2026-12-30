import axios from 'axios';

type Result = 'ready' | 'retry' | 'stop';

export async function checkHealth(baseURL: string, signal: AbortSignal): Promise<Result> {
  try {
    // No auth interceptor, saved token or credentials on this read-only probe.
    const response = await axios.get('/health', {
      baseURL, signal, params: { ready: Date.now() }, timeout: 125000, withCredentials: false, validateStatus: () => true,
    });
    if (response.status === 200 && response.data?.status === 'UP') return 'ready';
    // A proxy may serve a temporary HTML page before the application starts.
    // Only the JSON UP above is proof of readiness.
    if (response.status >= 500 || response.status === 408 ||
        (response.status >= 200 && response.status < 300)) return 'retry';
    return 'stop';
  } catch {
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
export function loginReadiness(probe: (signal: AbortSignal) => Promise<Result>, wait = pause) {
  const controller = new AbortController();
  const {signal} = controller;
  let pending: Promise<boolean> | undefined;
  let readyUntil = 0;

  async function run() {
    // Allow one slow request to complete across a cold boot. Bound the entire
    // run separately, including backoff, even on a persistently down server.
    const deadline = Date.now() + 180000;
    const attempt = new AbortController();
    const cancel = () => attempt.abort();
    signal.addEventListener('abort', cancel, {once:true});
    const timer = setTimeout(cancel, 180000);
    try {
      for (const delay of [0, 2000, 4000, 8000, 12000, 15000, 20000, 20000, 20000, 20000, 20000, 20000, 15000]) {
        if (delay) await wait(delay, attempt.signal);
        if (attempt.signal.aborted || Date.now() >= deadline) return false;
        const result = await probe(attempt.signal);
        if (attempt.signal.aborted || Date.now() >= deadline || result === 'stop') return false;
        if (result === 'ready') {
          readyUntil = Date.now() + 30000;
          return true;
        }
      }
      return false;
    } finally {
      clearTimeout(timer);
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
