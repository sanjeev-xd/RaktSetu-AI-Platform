import {api,USE_MOCKS,delay} from './api';
import {isMissingProfile} from './apiErrors';
export type OrganizationRole = 'hospital' | 'bank';
export interface OrganizationInput {
  name: string;
  registrationNumber: string;
  address: string;
  city: string;
  latitude: number;
  longitude: number;
}
export interface OrganizationProfile extends OrganizationInput {
  id: string;
  verified: boolean;
  verificationStatus: 'PENDING' | 'APPROVED' | 'REJECTED';
  rejectionReason: string | null;
}
type OrganizationResponse = Omit<OrganizationProfile, 'name'> & {name?: string; hospitalName?: string};
const organizationPath = (role: OrganizationRole) => role === 'bank' ? '/blood-banks/me' : '/hospitals/me';
const normalizeOrganization = (data: OrganizationResponse): OrganizationProfile => ({
  ...data, name: data.name ?? data.hospitalName ?? '',
});

export const organizationService = {
  async load(role: OrganizationRole) {
    try {
      return normalizeOrganization((await api.get<OrganizationResponse>(organizationPath(role))).data);
    } catch (error) {
      if (isMissingProfile(error)) return null;
      throw error;
    }
  },
  async save(role: OrganizationRole, input: OrganizationInput, exists: boolean) {
    const {name, ...fields} = input;
    const body = role === 'bank' ? {...fields, name} : {...fields, hospitalName: name};
    const path = organizationPath(role);
    const response = exists ? await api.put<OrganizationResponse>(path, body) : await api.post<OrganizationResponse>(path, body);
    return normalizeOrganization(response.data);
  },
};
export interface HospitalProfile {
  id: string;
  hospitalName: string;
  registrationNumber: string;
  address: string;
  city: string;
  latitude: number;
  longitude: number;
  verified: boolean;
}

export const hospitalService={
profile:():Promise<HospitalProfile>=>USE_MOCKS?delay({id:'city-care',hospitalName:'City Care Hospital',registrationNumber:'DEMO-LIC-0001',address:'12 Hospital Road',city:'Pune',latitude:18.52,longitude:73.85,verified:true}):api.get<HospitalProfile>('/hospitals/me').then(r=>r.data),
bloodBankProfile:()=>USE_MOCKS?delay({id:'city-care-bank',name:'City Care Blood Bank',address:'12 Hospital Road',city:'Pune',verified:true}):api.get('/blood-banks/me').then(r=>r.data),
confirmDonation:(requestCode:string,contactId:string):Promise<void>=>USE_MOCKS?delay(undefined):api.post(`/requests/${encodeURIComponent(requestCode)}/donor-requests/${encodeURIComponent(contactId)}/complete`).then(()=>undefined),
history:()=>USE_MOCKS?delay([]):api.get('/hospitals/me/requests').then(r=>r.data)};
