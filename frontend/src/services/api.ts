import axios from 'axios';
import { attachAuthInterceptors } from './authInterceptors.ts';
import { isMockMode } from './runtimeMode.ts';
import { monitorSlowRequests } from './slowRequests.ts';

const runtimeEnv=import.meta.env??{};
const hosted = runtimeEnv.MODE === 'cloud' || runtimeEnv.MODE === 'pilot';
const options = {baseURL:runtimeEnv.VITE_API_BASE_URL,
  timeout: hosted ? 600_000 : 0, allowAbsoluteUrls: false};
export const api=axios.create(options);
export const publicApi=axios.create(options);
export const USE_MOCKS=isMockMode(runtimeEnv.PROD === true, runtimeEnv.VITE_USE_MOCKS);
export const delay=<T,>(v:T,ms=350)=>new Promise<T>(r=>setTimeout(()=>r(v),ms));

if (hosted) {
  let waitingClients = 0;
  for (const client of [api, publicApi]) monitorSlowRequests(client, visible => {
    waitingClients += visible ? 1 : -1;
    const status = document.getElementById('service-wait');
    if (status) status.hidden = waitingClients === 0;
  });
}

attachAuthInterceptors(api, () => {
  if (typeof window !== 'undefined' && window.location.pathname !== '/login') {
    window.location.assign('/login?session=expired');
  }
});
