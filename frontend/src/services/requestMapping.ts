import type { BloodRequest } from './requestService';

export type BackendBloodGroup = 'O_NEGATIVE' | 'O_POSITIVE' | 'A_NEGATIVE' | 'A_POSITIVE' | 'B_NEGATIVE' | 'B_POSITIVE' | 'AB_NEGATIVE' | 'AB_POSITIVE';
export type BackendComponent = 'RBC' | 'PLASMA' | 'PLATELETS';
export type BackendUrgency = 'ROUTINE' | 'URGENT' | 'EMERGENCY';

const groupToBackend: Record<string, BackendBloodGroup> = {
  'O+': 'O_POSITIVE', 'O-': 'O_NEGATIVE', 'A+': 'A_POSITIVE', 'A-': 'A_NEGATIVE',
  'B+': 'B_POSITIVE', 'B-': 'B_NEGATIVE', 'AB+': 'AB_POSITIVE', 'AB-': 'AB_NEGATIVE',
};
const groupToFrontend = Object.fromEntries(Object.entries(groupToBackend).map(([front, back]) => [back, front])) as Record<BackendBloodGroup, string>;
const componentToBackend: Record<string, BackendComponent> = { RBC: 'RBC', Plasma: 'PLASMA', PLASMA: 'PLASMA', Platelets: 'PLATELETS', PLATELETS: 'PLATELETS' };
const componentToFrontend: Record<BackendComponent, string> = { RBC: 'RBC', PLASMA: 'Plasma', PLATELETS: 'Platelets' };
const urgencyToBackend: Record<string, BackendUrgency> = { NORMAL: 'ROUTINE', ROUTINE: 'ROUTINE', URGENT: 'URGENT', CRITICAL: 'EMERGENCY', EMERGENCY: 'EMERGENCY' };
const urgencyToFrontend: Record<BackendUrgency, BloodRequest['urgency']> = { ROUTINE: 'NORMAL', URGENT: 'URGENT', EMERGENCY: 'CRITICAL' };

export const toBackendBloodGroup = (group: string): BackendBloodGroup => {
  const mapped = groupToBackend[group];
  if (!mapped) throw new Error(`Unsupported blood group: ${group}`);
  return mapped;
};
export const fromBackendBloodGroup = (group: BackendBloodGroup): string => groupToFrontend[group];
export const toBackendComponent = (component: string): BackendComponent => {
  const mapped = componentToBackend[component];
  if (!mapped) throw new Error(`Unsupported blood component: ${component}`);
  return mapped;
};
export const fromBackendComponent = (component: BackendComponent): string => componentToFrontend[component];

export function toBackendRequest(request: Omit<BloodRequest, 'id'>) {
  const group = groupToBackend[request.group];
  const component = componentToBackend[request.component];
  const urgency = urgencyToBackend[request.urgency];
  if (!group) throw new Error(`Unsupported blood group: ${request.group}`);
  if (!component) throw new Error(`Unsupported blood component: ${request.component}`);
  if (!urgency) throw new Error(`Unsupported urgency: ${request.urgency}`);
  if (!Number.isInteger(request.units) || request.units <= 0) throw new Error('Units must be a positive whole number.');

  return { group, component, units: request.units, urgency, hospital: request.hospital, city: request.city };
}

export function fromBackendRequest(response: {
  id: string; group: BackendBloodGroup; component: BackendComponent; units: number; directReceivedUnits?: number;
  urgency: BackendUrgency; hospital: string; city: string; status?: string; createdAt?: string; updatedAt?: string;
}): BloodRequest {
  return {
    id: response.id,
    group: groupToFrontend[response.group],
    component: componentToFrontend[response.component],
    units: response.units,
    ...(response.directReceivedUnits === undefined ? {} : { directReceivedUnits: response.directReceivedUnits }),
    urgency: urgencyToFrontend[response.urgency],
    hospital: response.hospital,
    city: response.city,
    status: response.status,
    createdAt: response.createdAt,
    updatedAt: response.updatedAt,
  };
}

export function fromBackendHistoryItem(response: {
  requestCode: string; group: BackendBloodGroup; component: BackendComponent; units: number; directReceivedUnits?: number;
  urgency: BackendUrgency; hospital: string; city: string; status: string; createdAt: string;
}): BloodRequest {
  return fromBackendRequest({ ...response, id: response.requestCode, updatedAt: response.createdAt });
}
