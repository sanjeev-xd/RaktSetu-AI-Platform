import {api,USE_MOCKS,delay} from './api';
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
