import { api, USE_MOCKS, delay } from './api.ts';
import {adminQuery} from './adminMapping.ts';
import type {AxiosInstance} from 'axios';
import {mapAdminInventory, type AdminInventoryItem, type BackendAdminInventory} from './inventoryMapping.ts';

export type AdminPage<T>={content:T[];page:number;size:number;totalElements:number;totalPages:number};
export type AdminUser={id:string;name:string;email:string;role:string;enabled:boolean;verified:boolean;createdAt:string};
export type AdminVerification={profileId:string;userId:string;name:string;email:string;registrationNumber:string|null;address:string|null;city:string;status:'PENDING'|'APPROVED'|'REJECTED';rejectionReason:string|null;createdAt:string;verifiedAt:string|null;type:'HOSPITAL'|'BLOOD_BANK'|'DONOR';reviewRevision:number|null};
export type AdminVerificationQuery = {type?: 'ALL' | AdminVerification['type']; search?: string; status?: AdminVerification['status']; page?: number; size?: number};
export type AdminRequest={id:string;requestCode:string;hospitalName:string;city:string;group:string;component:string;units:number;urgency:string;status:string;createdAt:string;matchedContacts:number;acceptedContacts:number;completedDonations:number};
export type AdminDonorContact={id:string;requestCode:string;status:string;donorReference:string;createdAt:string;respondedAt:string|null;completedAt:string|null};
export type AuditItem={id:string;adminUserId:string;adminEmail:string;action:string;targetEntityType:string;targetEntityId:string;actionTimestamp:string;actionResult:string;reason:string|null;metadata:string|null};
export type AdminDonation={id:string;requestCode:string;hospitalName:string;city:string;donorReference:string;status:string;completedAt:string|null};
export type {AdminInventoryItem};
export type AdminDashboard={totalDonors:number;totalHospitals:number;totalBloodBanks:number;totalBloodRequests:number;pendingRequests:number;completedDonations:number;availableDonors:number;unavailableDonors:number;pendingHospitalVerifications:number;pendingBloodBankVerifications:number;recentActivities:AuditItem[]};
export type AdminAnalytics={donorsByBloodGroup:Record<string,number>;requestsByBloodGroup:Record<string,number>;monthlyRequests:{month:string;count:number}[];monthlyCompletedDonations:{month:string;count:number}[];hospitalRegistrations:{month:string;count:number}[];bloodBankRegistrations:{month:string;count:number}[];emergencyRequests:number;urgentRequests:number;routineRequests:number;requestCompletionRate:number;availableDonors:number;unavailableDonors:number;hospitalsPending:number;hospitalsVerified:number;bloodBanksPending:number;bloodBanksVerified:number};
const emptyPage=<T,>():AdminPage<T>=>({content:[],page:0,size:20,totalElements:0,totalPages:0});
export function createAdminService(client:AxiosInstance,useMocks:boolean){return {
 dashboard:async():Promise<AdminDashboard>=>useMocks?delay({totalDonors:0,totalHospitals:0,totalBloodBanks:0,totalBloodRequests:0,pendingRequests:0,completedDonations:0,availableDonors:0,unavailableDonors:0,pendingHospitalVerifications:0,pendingBloodBankVerifications:0,recentActivities:[]}): (await client.get<AdminDashboard>('/admin/dashboard')).data,
 users:async(params:Record<string,unknown>={}):Promise<AdminPage<AdminUser>>=>useMocks?delay(emptyPage()):(await client.get<AdminPage<AdminUser>>('/admin/users',{params:adminQuery(params)})).data,
 verifications:async(params:AdminVerificationQuery={}):Promise<AdminPage<AdminVerification>>=>useMocks?delay(emptyPage()):(await client.get<AdminPage<AdminVerification>>('/admin/verifications',{params:adminQuery(params)})).data,
 decideVerification:async(type:'HOSPITAL'|'BLOOD_BANK'|'DONOR',id:string,decision:'approve'|'reject',reason?:string,expectedRevision?:number|null)=>{if(useMocks)return delay({});const path=type==='HOSPITAL'?'hospitals':type==='DONOR'?'donors':'blood-banks';return (await client.put(`/admin/${path}/${encodeURIComponent(id)}/${decision==='approve'?'verify':'reject'}`,decision==='reject'?{reason}:reason?{documentNumber:reason}:undefined,type==='DONOR'?{params:{expectedRevision}}:undefined)).data},
 requests:async(params:Record<string,unknown>={}):Promise<AdminPage<AdminRequest>>=>useMocks?delay(emptyPage()):(await client.get<AdminPage<AdminRequest>>('/admin/requests',{params:adminQuery(params)})).data,
 donorContacts:async(requestCode:string):Promise<AdminDonorContact[]>=>useMocks?delay([]):(await client.get<AdminDonorContact[]>(`/admin/requests/${encodeURIComponent(requestCode)}/donor-contacts`)).data,
 analytics:async():Promise<AdminAnalytics>=>useMocks?delay({donorsByBloodGroup:{},requestsByBloodGroup:{},monthlyRequests:[],monthlyCompletedDonations:[],hospitalRegistrations:[],bloodBankRegistrations:[],emergencyRequests:0,urgentRequests:0,routineRequests:0,requestCompletionRate:0,availableDonors:0,unavailableDonors:0,hospitalsPending:0,hospitalsVerified:0,bloodBanksPending:0,bloodBanksVerified:0}):(await client.get<AdminAnalytics>('/admin/analytics')).data,
 audit:async(params:Record<string,unknown>={}):Promise<AdminPage<AuditItem>>=>useMocks?delay(emptyPage()):(await client.get<AdminPage<AuditItem>>('/admin/audit-logs',{params:adminQuery(params)})).data,
 donations:async(params:Record<string,unknown>={}):Promise<AdminPage<AdminDonation>>=>useMocks?delay(emptyPage()):(await client.get<AdminPage<AdminDonation>>('/admin/donations',{params:adminQuery(params)})).data,
 inventory:async(params:Record<string,unknown>={page:0,size:20}):Promise<AdminPage<AdminInventoryItem>>=>{if(useMocks)throw new Error('Admin inventory is available only when connected to the live backend.');const page=(await client.get<AdminPage<BackendAdminInventory>>('/admin/inventory',{params:adminQuery(params)})).data;return {...page,content:page.content.map(mapAdminInventory)}},
 setUserEnabled:async(id:string,enabled:boolean,reason?:string,expectedRevision?:number|null)=>{if(useMocks)return delay({});return (await client.patch(`/admin/users/${encodeURIComponent(id)}/status`,{enabled,reason})).data},
};}
export const adminService=createAdminService(api,USE_MOCKS);
