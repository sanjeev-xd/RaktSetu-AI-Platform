import type { AxiosInstance } from 'axios';
import { api } from './api.ts';

export type BankAssignmentStatus =
  | 'PENDING'
  | 'ACCEPTED'
  | 'REJECTED'
  | 'FULFILLED'
  | 'CLOSED_CANCELLED'
  | 'CLOSED_FULFILLED';

export type BankAssignmentDecision = 'ACCEPTED' | 'REJECTED';
export type AssignmentBloodGroup =
  | 'O_NEGATIVE' | 'O_POSITIVE' | 'A_NEGATIVE' | 'A_POSITIVE'
  | 'B_NEGATIVE' | 'B_POSITIVE' | 'AB_NEGATIVE' | 'AB_POSITIVE';
export type AssignmentComponent = 'RBC' | 'PLASMA' | 'PLATELETS';
export type AssignmentUrgency = 'ROUTINE' | 'URGENT' | 'EMERGENCY';

export interface BankRequestAssignment {
  assignmentId: string;
  requestCode: string;
  hospitalName: string;
  city: string;
  bloodGroup: AssignmentBloodGroup;
  component: AssignmentComponent;
  units: number;
  urgency: AssignmentUrgency;
  status: BankAssignmentStatus;
  createdAt: string;
  respondedAt: string | null;
  closedAt: string | null;
  fulfilledAt: string | null;
}

export interface HospitalBankAssignment {
  assignmentId: string;
  bloodBankName: string;
  city: string;
  status: BankAssignmentStatus;
  createdAt: string;
  respondedAt: string | null;
  closedAt: string | null;
  fulfilledAt: string | null;
}

export interface BloodBankReleaseLine {
  inventoryBatchId: string;
  releasedUnits: number;
}

export interface BloodBankReleaseResponse {
  releaseId: string;
  requestCode: string;
  assignmentId: string;
  releasedUnits: number;
  releasedAt: string;
  lines: BloodBankReleaseLine[];
}

export interface BloodBankReleaseHistory {
  releaseId: string;
  requestCode: string;
  hospitalName: string;
  city: string;
  bloodGroup: AssignmentBloodGroup;
  component: AssignmentComponent;
  releasedUnits: number;
  releasedAt: string;
  lines: BloodBankReleaseLine[];
}

export function createBloodBankRequestService(client: Pick<AxiosInstance, 'get' | 'put' | 'post'> = api) {
  return {
    listForBank: async (): Promise<BankRequestAssignment[]> =>
      (await client.get<BankRequestAssignment[]>('/blood-banks/me/requests')).data,

    decide: async (assignmentId: string, decision: BankAssignmentDecision): Promise<BankRequestAssignment> =>
      (await client.put<BankRequestAssignment>(
        `/blood-banks/me/requests/${encodeURIComponent(assignmentId)}/decision`,
        { decision },
      )).data,

    confirmRelease: async (assignmentId: string, expectedUnits?: number): Promise<BloodBankReleaseResponse> =>
      (await client.post<BloodBankReleaseResponse>(
        `/blood-banks/me/requests/${encodeURIComponent(assignmentId)}/release`,
        undefined,
        expectedUnits === undefined ? undefined : { params: { expectedUnits } },
      )).data,

    listReleaseHistoryForBank: async (): Promise<BloodBankReleaseHistory[]> =>
      (await client.get<BloodBankReleaseHistory[]>('/blood-banks/me/releases')).data,

    listForHospitalRequest: async (requestCode: string): Promise<HospitalBankAssignment[]> =>
      (await client.get<HospitalBankAssignment[]>(
        `/requests/${encodeURIComponent(requestCode)}/bank-assignments`,
      )).data,
  };
}

export const bloodBankRequestService = createBloodBankRequestService();
