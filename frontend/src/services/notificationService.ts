import { api, USE_MOCKS, delay } from './api';

export type NotificationType = 'DONOR_CONSENT_REQUEST'|'DONOR_ACCEPTED'|'DONOR_REJECTED'|'DONATION_COMPLETED'|'EMERGENCY_BLOOD_REQUEST'|'DONOR_AVAILABILITY_UPDATED'|'DONOR_ELIGIBILITY_UPDATED'|'ADMIN_PLATFORM_EVENT';
export type ApiNotification = { id:string; recipientUserId:string; title:string; message:string; type:NotificationType; relatedRequestId:string|null; read:boolean; createdAt:string };
const demoItems:ApiNotification[]=[
  {id:'demo-1',recipientUserId:'demo-user',title:'Emergency request',message:'An emergency blood request is available near you.',type:'EMERGENCY_BLOOD_REQUEST',relatedRequestId:null,read:false,createdAt:new Date(Date.now()-120000).toISOString()},
  {id:'demo-2',recipientUserId:'demo-user',title:'Request update',message:'Your response was received.',type:'DONOR_ACCEPTED',relatedRequestId:null,read:false,createdAt:new Date(Date.now()-3600000).toISOString()},
];

export const notificationService = {
  list: async (): Promise<ApiNotification[]> => USE_MOCKS ? delay(demoItems) : (await api.get<ApiNotification[]>('/notifications')).data,
  unreadCount: async (): Promise<number> => USE_MOCKS ? delay(demoItems.filter(n=>!n.read).length) : (await api.get<{unreadCount:number}>('/notifications/unread-count')).data.unreadCount,
  markRead: async (id:string): Promise<ApiNotification|unknown> => USE_MOCKS ? delay({id}) : (await api.post<ApiNotification>(`/notifications/${encodeURIComponent(id)}/read`)).data,
  markAllRead: async (): Promise<number> => USE_MOCKS ? delay(0) : (await api.post<{unreadCount:number}>('/notifications/read-all')).data.unreadCount,
};
