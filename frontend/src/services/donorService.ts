import { api, USE_MOCKS, delay } from './api';

export type BackendDonorProfile = {
  id: string; name: string; email: string; phone: string; bloodGroup: string;
  dateOfBirth: string; age: number; city: string; address: string | null;
  availability: 'AVAILABLE' | 'UNAVAILABLE'; donationDates: string[];
  lastDonationDate: string | null; nextEligibleDate: string | null;
  donationIntervalPassed: boolean; verified: boolean; verificationStatus: 'PENDING' | 'APPROVED' | 'REJECTED'; rejectionReason: string | null;
};
export type BackendDonorRequest = {
  id: string; requestCode: string; group: string; component: string; units: number;
  urgency: string; hospital: string; city: string; status: 'PENDING' | 'ACCEPTED' | 'REJECTED' | 'COMPLETED';
  requestStatus: 'CREATED' | 'CANCELLED';
  createdAt: string; respondedAt: string | null;
};
export type DonorProfileInput = {
  bloodGroup: string; dateOfBirth: string; city: string; address?: string;
  latitude?: number | null; longitude?: number | null; availability: 'AVAILABLE' | 'UNAVAILABLE';
};

export const donorService = {
  profile: async (): Promise<BackendDonorProfile> => USE_MOCKS
    ? delay({ id: 'D102', name: 'Aarav Sharma', email: 'demo@example.com', phone: '', bloodGroup: 'O_NEGATIVE', dateOfBirth: '1996-04-12', age: 30, city: 'Pune', address: null, availability: 'AVAILABLE', donationDates: [], lastDonationDate: null, nextEligibleDate: null, donationIntervalPassed: true, verified: false, verificationStatus: 'APPROVED', rejectionReason: null })
    : (await api.get<BackendDonorProfile>('/donors/me')).data,
  createProfile: async (input: DonorProfileInput) => (await api.post<BackendDonorProfile>('/donors/me', input)).data,
  updateProfile: async (input: DonorProfileInput) => (await api.put<BackendDonorProfile>('/donors/me', input)).data,
  setAvailability: async (availability: 'AVAILABLE' | 'UNAVAILABLE') => USE_MOCKS
    ? delay({ id: 'D102', name: 'Aarav Sharma', email: 'demo@example.com', phone: '', bloodGroup: 'O_NEGATIVE', dateOfBirth: '1996-04-12', age: 30, city: 'Pune', address: null, availability, donationDates: [], lastDonationDate: null, nextEligibleDate: null, donationIntervalPassed: true, verified: false, verificationStatus: 'APPROVED', rejectionReason: null } satisfies BackendDonorProfile)
    : (await api.patch<BackendDonorProfile>('/donors/me/availability', { availability })).data,
  requests: async (): Promise<BackendDonorRequest[]> => USE_MOCKS ? delay([]) : (await api.get<BackendDonorRequest[]>('/donors/me/requests')).data,
  respond: async (id: string, status: 'ACCEPTED' | 'REJECTED', shareContact = false) =>
    (await api.put<BackendDonorRequest>(`/donors/me/requests/${encodeURIComponent(id)}/decision`,
      shareContact ? { status, shareContact } : { status })).data,
};
