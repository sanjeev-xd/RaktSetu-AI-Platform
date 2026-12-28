import axios from 'axios';

export const isMissingProfile = (error: unknown) => axios.isAxiosError(error) && error.response?.status === 404;

export function apiErrorMessage(error: unknown): string {
  if (!axios.isAxiosError(error)) {
    return error instanceof Error ? error.message : 'Something went wrong. Please try again.';
  }

  if (!error.response || [502,503,504].includes(error.response.status)) {
    const write = !['get','head','options'].includes(error.config?.method?.toLowerCase() ?? 'get');
    return 'The service may be starting or unavailable. ' +
      (write ? 'Check whether your request completed before submitting again.' : 'Please try again in a few minutes.');
  }
  if (error.response.status === 401 && error.config?.url?.endsWith('/auth/login')) {
    return 'Sign-in failed. Check your email and password.';
  }
  const data = error.response?.data as { detail?: unknown; message?: unknown; error?: unknown } | undefined;
  const detail = data?.detail ?? data?.message ?? data?.error;
  if (typeof detail === 'string' && detail.trim()) return detail;
  if (error.response?.status === 400) return 'Please check the request details and try again.';
  if (error.response?.status === 401) return 'Your session expired or is invalid. Please sign in again.';
  if (error.response?.status === 403) return 'You do not have permission to perform this action.';
  if (error.response?.status === 404) return 'The requested account or profile was not found.';
  if (error.response?.status === 409) return 'This request conflicts with the current account or profile state.';
  return `The API returned HTTP ${error.response.status}. Please try again.`;
}
