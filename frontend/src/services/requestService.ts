import { api, USE_MOCKS, delay } from './api';
import { fromBackendHistoryItem, fromBackendRequest, toBackendRequest } from './requestMapping';

export type Urgency = 'NORMAL' | 'URGENT' | 'CRITICAL';
export interface BloodRequest {
  id: string;
  group: string;
  component: string;
  units: number;
  directReceivedUnits?: number;
  urgency: Urgency;
  hospital: string;
  city: string;
  status?: string;
  createdAt?: string;
  updatedAt?: string;
}

type BackendBloodRequest = {
  id: string;
  group: 'O_NEGATIVE' | 'O_POSITIVE' | 'A_NEGATIVE' | 'A_POSITIVE' | 'B_NEGATIVE' | 'B_POSITIVE' | 'AB_NEGATIVE' | 'AB_POSITIVE';
  component: 'RBC' | 'PLASMA' | 'PLATELETS';
  units: number;
  directReceivedUnits?: number;
  urgency: 'ROUTINE' | 'URGENT' | 'EMERGENCY';
  hospital: string;
  city: string;
  status: string;
  createdAt: string;
  updatedAt: string;
};

type BackendBloodRequestHistory = Omit<BackendBloodRequest, 'id' | 'updatedAt'> & {
  requestCode: string;
};

export const requestService = {
  create: async (request: Omit<BloodRequest, 'id'>): Promise<BloodRequest> => {
    if (USE_MOCKS) return delay({ ...request, id: `REQ-${Math.floor(1000 + Math.random() * 9000)}`, status: 'CREATED' });
    const body = toBackendRequest(request);
    const response = await api.post<BackendBloodRequest>('/requests', body);
    return fromBackendRequest(response.data);
  },

  cancel: async (requestId: string): Promise<BloodRequest> => {
    if (USE_MOCKS) return delay({ id: requestId, group: '', component: '', units: 0, urgency: 'NORMAL', hospital: '', city: '', status: 'CANCELLED' });
    const response = await api.patch<BackendBloodRequest>(`/requests/${encodeURIComponent(requestId)}/cancel`);
    return fromBackendRequest(response.data);
  },

  confirmDirectFulfillment: async (requestId: string, totalReceivedUnits: number): Promise<BloodRequest> => {
    const response = await api.patch<BackendBloodRequest>(
      `/requests/${encodeURIComponent(requestId)}/direct-fulfillment`, { totalReceivedUnits },
    );
    return fromBackendRequest(response.data);
  },

  listMine: async (): Promise<BloodRequest[]> => {
    if (USE_MOCKS) return delay([]);
    const response = await api.get<BackendBloodRequestHistory[]>('/requests');
    return response.data.map(fromBackendHistoryItem);
  },
};
