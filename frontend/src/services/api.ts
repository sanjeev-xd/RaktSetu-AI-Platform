import axios from 'axios';
import { attachAuthInterceptors } from './authInterceptors.ts';
import { isMockMode } from './runtimeMode.ts';

const runtimeEnv=import.meta.env??{};
export const api=axios.create({baseURL:runtimeEnv.VITE_API_BASE_URL});
export const USE_MOCKS=isMockMode(runtimeEnv.PROD === true, runtimeEnv.VITE_USE_MOCKS);
export const delay=<T,>(v:T,ms=350)=>new Promise<T>(r=>setTimeout(()=>r(v),ms));

attachAuthInterceptors(api, () => {
  if (typeof window !== 'undefined' && window.location.pathname !== '/login') {
    window.location.assign('/login?session=expired');
  }
});
