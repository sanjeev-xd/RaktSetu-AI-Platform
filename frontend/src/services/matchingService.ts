import {api,USE_MOCKS,delay} from './api';
import type { BloodBankMatch } from './inventoryService';
export type DonorMatchResult = { donorProfileId: string; donorReference: string; bloodGroup: string; city: string; compatibilityScore: number; distanceKm: number | null; nextEligibleDate: string | null; clinicalAssessmentNotice: string };
export type HospitalDonorRequest = { id: string; requestCode: string; group: string; component: string; units: number; status: 'PENDING'|'ACCEPTED'|'REJECTED'|'COMPLETED'; createdAt: string; respondedAt: string | null; donorReference: string; donorName: string | null; donorPhone: string | null };
export interface Donor{id:string;compat:number;km:number;available:boolean;resp:number;score:number;status:'idle'|'notified'|'accepted'|'confirmed'}
// Compatibility comes from a deterministic rules table (never ML). Only the ranking score is predicted.
export const COMPATIBLE:Record<string,string[]>={'O-':['O-'],'O+':['O+','O-'],'A-':['A-','O-'],'A+':['A+','A-','O+','O-'],'B-':['B-','O-'],'B+':['B+','B-','O+','O-'],'AB-':['AB-','A-','B-','O-'],'AB+':['AB+','AB-','A+','A-','B+','B-','O+','O-']};
const D:Donor[]=[['D102',100,2.1,87,95.2],['D421',100,3.8,79,88.6],['D211',100,5.2,72,83.4],['D318',100,7.9,61,74.0]].map(([id,compat,km,resp,score])=>({id:id as string,compat:compat as number,km:km as number,available:true,resp:resp as number,score:score as number,status:'idle' as const}));
export const matchingService={
  rank:(requestId:string)=>USE_MOCKS?delay(D.map(d=>({...d})),1200):Promise.resolve([] as Donor[]),
  bloodBanks:(requestCode:string)=>USE_MOCKS?delay([] as BloodBankMatch[]):api.get<BloodBankMatch[]>(`/requests/${encodeURIComponent(requestCode)}/matches`).then(x=>x.data),
  donorMatches:(requestCode:string)=>api.get<DonorMatchResult[]>(`/requests/${encodeURIComponent(requestCode)}/donor-matches`).then(x=>x.data),
  donorRequests:(requestCode:string)=>api.get<HospitalDonorRequest[]>(`/requests/${encodeURIComponent(requestCode)}/donor-requests`).then(x=>x.data),
  inviteDonor:(requestCode:string,donorProfileId:string)=>api.post<HospitalDonorRequest>(`/requests/${encodeURIComponent(requestCode)}/donor-requests`,{donorProfileId}).then(x=>x.data),
  completeDonorRequest:(requestCode:string,id:string)=>api.post<HospitalDonorRequest>(`/requests/${encodeURIComponent(requestCode)}/donor-requests/${encodeURIComponent(id)}/complete`).then(x=>x.data),
};
