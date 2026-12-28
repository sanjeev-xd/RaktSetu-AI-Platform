import type { AxiosInstance, InternalAxiosRequestConfig } from 'axios';

export function monitorSlowRequests(client: AxiosInstance, show: (visible: boolean) => void, delay = 8000) {
  const pending = new WeakMap<InternalAxiosRequestConfig, () => void>();
  let count = 0;
  client.interceptors.request.use(config => {
    let slow = false;
    const timer = setTimeout(() => {
      slow = true;
      if (++count === 1) show(true);
    }, delay);
    pending.set(config, () => {
      clearTimeout(timer);
      if (slow && --count === 0) show(false);
      pending.delete(config);
    });
    return config;
  });
  client.interceptors.response.use(response => {
    pending.get(response.config)?.();
    return response;
  }, error => {
    pending.get(error?.config)?.();
    return Promise.reject(error);
  });
}
