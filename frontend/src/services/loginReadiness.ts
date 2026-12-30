import axios from 'axios';

type Result = 'ready' | 'retry' | 'stop';

export async function checkHealth(baseURL: string, signal: AbortSignal): Promise<Result> {
  try {
    // No auth interceptor, saved token or credentials on this read-only probe.
    const response = await axios.get('/health', {
      baseURL, signal, timeout: 20000, withCredentials: false, validateStatus: () => true,
    });
    if (response.status === 200 && response.data?.status === 'UP') return 'ready';
    if ([408, 500, 502, 503, 504].includes(response.status)) return 'retry';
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
    const deadline = Date.now() + 120000;
    for (const delay of [0, 2000, 4000, 8000, 12000, 15000, 20000, 20000, 20000]) {
      if (delay) await wait(delay, signal);
      if (signal.aborted || Date.now() >= deadline) return false;
      const result = await probe(signal);
      if (signal.aborted || result === 'stop') return false;
      if (result === 'ready') {
        readyUntil = Date.now() + 30000;
        return true;
      }
    }
    return false;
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
