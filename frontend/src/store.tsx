import {createContext,useContext,useEffect,useState,useCallback,useRef,ReactNode} from 'react';
import {requestService,BloodRequest} from './services/requestService';import {matchingService,Donor} from './services/matchingService';import {BloodBankMatch} from './services/inventoryService';
import {notificationService,type ApiNotification} from './services/notificationService';import {hospitalService,organizationService,type OrganizationProfile} from './services/hospitalService';
import {mapNotification} from './services/notificationMapping';
import {USE_MOCKS} from './services/api';import {clearAuthSession,getAccessToken,getStoredRole,saveRole} from './services/authSession';import {apiErrorMessage} from './services/apiErrors';
export type Role='hospital'|'donor'|'bank'|'admin';export type Choice='reward'|'blood';export type Stock={rbc:number;plasma:number;platelets:number};
export interface UserProfile{name:string;bg:string;city:string;verified?:boolean;address?:string;registrationNumber?:string}
export interface PublicReq{id:string;name:string;phone:string;group:string;component:string;units:number;city:string;centre:string;status:string}
export interface Note{id:string|number;title:string;text:string;time:string;unread:boolean;to:Role;type?:string;relatedRequestId?:string|null;createdAt?:string}
export interface Flow{bank:'idle'|'checking'|'pending'|'accepted'|'rejected'|'insufficient';donors:'idle'|'ranking'|'ready'}
export const COMP:Record<string,keyof Stock|undefined>={RBC:'rbc',Plasma:'plasma',PLASMA:'plasma',Platelets:'platelets',PLATELETS:'platelets'};export const THRESHOLD=20;
const S=(rbc:number,plasma:number,platelets:number):Stock=>({rbc,plasma,platelets});
const INV0:Record<string,Stock>={'O-':S(12,8,4),'O+':S(84,31,12),'A-':S(18,7,3),'A+':S(126,44,15),'B-':S(14,6,3),'B+':S(93,40,11),'AB-':S(8,3,2),'AB+':S(32,14,5)};
const DAY=864e5;export const fmtDate=(d:Date)=>d.toLocaleDateString('en-GB',{day:'2-digit',month:'short',year:'numeric'});
const toNote=(item:ApiNotification,role:Role):Note=>({...mapNotification(item),to:role});
interface Pol{reward:number;validityMonths:number;cooldownDays:number}
interface DS{available:boolean;last:Date;total:number;choice:Choice|null;benefit:null|{units:number;issued:number;validUntil:Date};reward:null|{amount:number;status:string}}
type OrganizationState = {status:"loading" | "missing" | "ready" | "error"; details?: OrganizationProfile; error?: string};
interface Ctx{organization:OrganizationState; refreshOrganization:()=>Promise<void>; applyOrganization:(value:OrganizationProfile)=>void;publicReqs:PublicReq[];addPublicReq:(r:Omit<PublicReq,'id'|'status'>)=>void;resolvePublic:(id:string,s:string)=>void;reqs:(BloodRequest&{status:string})[];requestsLoading:boolean;requestsError:string;refreshRequests:()=>Promise<void>;matches:BloodBankMatch[];matchesLoading:boolean;matchesError:string;refreshMatches:(requestCode?:string)=>Promise<void>;cancelRequest:(id:string)=>Promise<void>;verified:{hospital:boolean;bank:boolean};pending:{id:string;name:string;type:string;city:string}[];verifyOrg:(id:string,ok:boolean)=>void;profile:UserProfile|null;setProfile:(p:UserProfile|null)=>void;role:Role;setRole:(r:Role)=>void;logout:()=>void;request:BloodRequest|null;donors:Donor[];donations:number;notes:Note[];unreadNotificationCount:number;notificationsLoading:boolean;notificationsError:string;refreshNotifications:()=>Promise<void>;read:(id:string|number)=>Promise<void>;readAll:()=>Promise<void>;toast:string;matching:boolean;flow:Flow;inventory:Record<string,Stock>;policy:Pol;history:{date:string;place:string;units:number}[];reqAt:number;allocs:{id:string;hospital:string;group:string;component:string;units:number;date:string}[];alloc:null|{before:number;units:number;after:number};
donor:{available:boolean;pref:boolean;last:Date;next:Date;cooling:boolean;daysLeft:number;total:number;benefit:DS['benefit'];reward:DS['reward']};
create:(r:Omit<BloodRequest,'id'>)=>Promise<void>;setStatus:(id:string,s:Donor['status'])=>Promise<void>;notify:(t:string,to?:Role)=>void;bankDecide:(a:boolean)=>void;
updateStock:(g:string,k:keyof Stock,delta:number)=>void;donorAccept:(c:Choice)=>void;setDonorAvail:(v:boolean)=>void;claimBenefit:()=>void;setPolicy:(p:Pol)=>void}
const C=createContext<Ctx>(null!);export const useStore=()=>useContext(C);
export function Provider({children}:{children:ReactNode}){
const [role,setRoleState]=useState<Role>(()=>getStoredRole()??'hospital'),[request,setRequest]=useState<BloodRequest|null>(null),[donors,setDonors]=useState<Donor[]>([]),[donations,setDon]=useState(24),[notes,setNotes]=useState<Note[]>([]),[toast,setToast]=useState(''),
[flow,setFlow]=useState<Flow>({bank:'idle',donors:'idle'}),[inv,setInv]=useState(INV0),[policy,setPolicy]=useState<Pol>({reward:500,validityMonths:6,cooldownDays:90}),[alloc,setAlloc]=useState<Ctx['alloc']>(null),[history,setHistory]=useState<Ctx['history']>([]),[publicReqs,setPub]=useState<PublicReq[]>([]),[reqs,setReqs]=useState<Ctx['reqs']>([]),[verified,setVerified]=useState({hospital:false,bank:true}),[pending,setPending]=useState([{id:'city-care',name:'City Care Hospital',type:'Hospital',city:'Pune'},{id:'p2',name:'Lakeview Clinic',type:'Hospital',city:'Pune'},{id:'p3',name:'Green Cross Blood Bank',type:'Blood bank',city:'Mumbai'}]),[profile,setProfile]=useState<Ctx['profile']>(null),[reqAt,setReqAt]=useState(0),[allocs,setAllocs]=useState<Ctx['allocs']>([]),
[d,setD]=useState<DS>({available:true,last:new Date(Date.now()-100*DAY),total:5,choice:null,benefit:null,reward:null});
const [requestsLoading,setRequestsLoading]=useState(false),[requestsError,setRequestsError]=useState(''),[matches,setMatches]=useState<BloodBankMatch[]>([]),[matchesLoading,setMatchesLoading]=useState(false),[matchesError,setMatchesError]=useState('');
const [unreadNotificationCount,setUnreadNotificationCount]=useState(0),[notificationsLoading,setNotificationsLoading]=useState(false),[notificationsError,setNotificationsError]=useState('');
const token = getAccessToken();
const [organizationResult, setOrganizationResult] = useState<{token: string | null; state: OrganizationState}>();
const organizationRead = useRef(0);
const organization: OrganizationState = organizationResult?.token === token && organizationResult
  ? organizationResult.state : {status: 'loading'};
const applyOrganization = useCallback((value: OrganizationProfile) => {
  if (getAccessToken() !== token) return;
  organizationRead.current++;
  setOrganizationResult({token, state: {status: 'ready', details: value}});
  if (role === 'hospital') setProfile({name: value.name, bg: '', city: value.city, verified: value.verified,
    address: value.address, registrationNumber: value.registrationNumber});
}, [role, token]);
const refreshOrganization = useCallback(async () => {
  if (USE_MOCKS || !token || (role !== 'hospital' && role !== 'bank')) return;
  const read = ++organizationRead.current;
  try {
    const value = await organizationService.load(role);
    if (getAccessToken() !== token || read !== organizationRead.current) return;
    if (value) applyOrganization(value);
    else {
      setOrganizationResult({token, state: {status: 'missing'}});
      if (role === 'hospital') setProfile(null);
    }
  } catch (error) {
    if (getAccessToken() !== token || read !== organizationRead.current) return;
    setOrganizationResult({token, state: {status: 'error', error: apiErrorMessage(error)}});
    if (role === 'hospital') setProfile(null);
  }
}, [role, token, applyOrganization]);
useEffect(() => {
  void refreshOrganization();
  const refresh = () => void refreshOrganization();
  window.addEventListener('focus', refresh);
  return () => window.removeEventListener('focus', refresh);
}, [refreshOrganization]);
const setRole=(nextRole:Role)=>{setRoleState(nextRole);saveRole(nextRole)};
const logout=()=>{
  clearAuthSession();setRoleState('hospital');setProfile(null);
  setRequest(null);setReqs([]);setMatches([]);setDonors([]);setNotes([]);setUnreadNotificationCount(0);
  setRequestsLoading(false);setMatchesLoading(false);setNotificationsLoading(false);
  setRequestsError('');setMatchesError('');setNotificationsError('');
  setFlow({bank:'idle',donors:'idle'});setAlloc(null);setAllocs([]);setHistory([]);setReqAt(0);setToast('');
};
const refreshMatches=useCallback(async(requestCode?:string)=>{const code=requestCode??request?.id;if(USE_MOCKS||!code||!getAccessToken())return;setMatchesLoading(true);setMatchesError('');const token=getAccessToken();try{const loaded=await matchingService.bloodBanks(code);if(getAccessToken()===token)setMatches(loaded)}catch(error){if(getAccessToken()===token){setMatchesError(apiErrorMessage(error));setMatches([])}}finally{if(getAccessToken()===token)setMatchesLoading(false)}},[request?.id]);
const refreshRequests=useCallback(async()=>{if(USE_MOCKS||!getAccessToken())return;setRequestsLoading(true);setRequestsError('');const token=getAccessToken();try{const loaded=await requestService.listMine();if(getAccessToken()!==token)return;const tracked=loaded.map(item=>({...item,status:item.status??'CREATED'}));setReqs(tracked);setRequest(tracked[0]??null);if(tracked[0])await refreshMatches(tracked[0].id);else setMatches([])}catch(error){if(getAccessToken()!==token)return;setRequestsError(apiErrorMessage(error));throw error}finally{if(getAccessToken()===token)setRequestsLoading(false)}},[refreshMatches]);
useEffect(()=>{if(role==='hospital'&&!USE_MOCKS&&organization.details?.verified)void refreshRequests().catch(()=>undefined)},[role,refreshRequests,organization.details?.verified]);
const refreshNotifications=useCallback(async()=>{if(!USE_MOCKS&&!getAccessToken()){setNotes([]);setUnreadNotificationCount(0);setNotificationsLoading(false);return}setNotificationsLoading(true);setNotificationsError('');const token=getAccessToken();try{const [items,count]=await Promise.all([notificationService.list(),notificationService.unreadCount()]);if(getAccessToken()!==token)return;setNotes(items.map(item=>toNote(item,role)));setUnreadNotificationCount(count)}catch(error){if(getAccessToken()!==token)return;setNotificationsError(apiErrorMessage(error));throw error}finally{if(getAccessToken()===token)setNotificationsLoading(false)}},[role]);
useEffect(()=>{void refreshNotifications().catch(()=>undefined)},[refreshNotifications]);
const notify=(text:string,to?:Role)=>{if(USE_MOCKS){setNotes(n=>[{id:Date.now()+Math.random(),title:text,text,time:'Just now',unread:true,to:to??role},...n]);setUnreadNotificationCount(n=>n+1)}setToast(text);setTimeout(()=>setToast(''),3500)};
const read=async(id:string|number)=>{const token=getAccessToken();await notificationService.markRead(String(id));if(getAccessToken()!==token)return;setNotes(n=>n.map(x=>x.id===id?{...x,unread:false}:x));setUnreadNotificationCount(n=>Math.max(0,n-1))};
const readAll=async()=>{const token=getAccessToken();const count=await notificationService.markAllRead();if(getAccessToken()!==token)return;setNotes(n=>n.map(x=>({...x,unread:false})));setUnreadNotificationCount(count)};
const next=new Date(+d.last+policy.cooldownDays*DAY),cooling=Date.now()<+next,donor={available:d.available&&!cooling,pref:d.available,last:d.last,next,cooling,daysLeft:Math.max(0,Math.ceil((+next-Date.now())/DAY)),total:d.total,benefit:d.benefit,reward:d.reward};
const matchDonors=async(id:string)=>{const token=getAccessToken();setFlow(f=>({...f,donors:'ranking'}));const ranked=await matchingService.rank(id);if(getAccessToken()!==token)return;setDonors(ranked);setFlow(f=>({...f,donors:'ready'}))};
const create=async(r:Omit<BloodRequest,'id'>)=>{const payload=!USE_MOCKS&&role==='hospital'&&profile?{...r,hospital:profile.name,city:profile.city}:r;const token=getAccessToken();const req=await requestService.create(payload);if(getAccessToken()!==token)return;const tracked:BloodRequest&{status:string}={...req,status:req.status??(USE_MOCKS?'Open':'CREATED')};setRequest(req);setReqs(l=>[tracked,...l]);setReqAt(Date.now());setDonors([]);setAlloc(null);notify(`${req.urgency} ${req.group} request ${req.id} created`,'hospital');
if(USE_MOCKS){setFlow({bank:'checking',donors:'idle'});(async()=>{await new Promise(x=>setTimeout(x,1400));const k=COMP[req.component],stock=k?inv[req.group]?.[k]??0:0;
if(stock>=req.units){setFlow({bank:'pending',donors:'idle'});notify(`Emergency request: ${req.units} units ${req.group} ${req.component} for ${req.hospital}`,'bank')}
else{setFlow({bank:'insufficient',donors:'idle'});notify('Blood bank stock is insufficient. Donor matching started.','hospital');await matchDonors(req.id)}})()}else{setFlow({bank:'checking',donors:'idle'});await refreshMatches(req.id);if(getAccessToken()!==token)return;setFlow({bank:'idle',donors:'idle'})}};
const bankDecide=(a:boolean)=>{if(!request)return;const k=COMP[request.component]!;
if(a){const before=inv[request.group][k];setInv(v=>({...v,[request.group]:{...v[request.group],[k]:before-request.units}}));setAlloc({before,units:request.units,after:before-request.units});setAllocs(a=>[{id:request.id,hospital:request.hospital,group:request.group,component:request.component,units:request.units,date:fmtDate(new Date())},...a]);setFlow({bank:'accepted',donors:'idle'});setReqs(l=>l.map(x=>x.id===request.id?{...x,status:'Fulfilled'}:x));notify(`City Care Blood Bank accepted your request. ${request.units} units allocated.`,'hospital')}
else{setFlow({bank:'rejected',donors:'idle'});notify('The blood bank could not fulfil your request. Donor matching started.','hospital');matchDonors(request.id)}};
const updateStock=(g:string,k:keyof Stock,delta:number)=>{setInv(v=>({...v,[g]:{...v[g],[k]:Math.max(0,v[g][k]+delta)}}));notify(`Inventory updated: ${g} ${k.toUpperCase()} ${delta>0?'+':''}${delta}`,'bank')};
const addPublicReq=(r:Omit<PublicReq,'id'|'status'>)=>{setPub(l=>[{...r,id:'PUB-'+Math.floor(1000+Math.random()*9000),status:'Open'},...l]);if(USE_MOCKS){setNotes(n=>[{id:Date.now()+Math.random(),title:'Public blood request',text:`Public blood request: ${r.units} units ${r.group} ${r.component} (${r.city})`,time:'Just now',unread:true,to:'bank'},...n]);setUnreadNotificationCount(n=>n+1)}};
const resolvePublic=(id:string,s:string)=>{setPub(l=>l.map(x=>x.id===id?{...x,status:s}:x));notify(`Public request ${s.toLowerCase()}`,'bank')};
const cancelRequest=async(id:string)=>{const token=getAccessToken();const cancelled=USE_MOCKS?null:await requestService.cancel(id);if(getAccessToken()!==token)return;setReqs(l=>l.map(x=>x.id===id?{...x,...cancelled,status:cancelled?.status??'CANCELLED'}:x));if(request?.id===id){setFlow({bank:'idle',donors:'idle'});setDonors([]);setRequest(USE_MOCKS?null:cancelled);notify('A hospital request was cancelled','donor');notify('A hospital request was cancelled','bank')}notify('Request cancelled','hospital')};
const verifyOrg=(id:string,ok:boolean)=>{setPending(p=>p.filter(x=>x.id!==id));if(id==='city-care')setVerified(v=>({...v,hospital:ok}));notify(ok?'Organisation verified':'Verification rejected','admin')};
const donorAccept=(c:Choice)=>{setD(x=>({...x,choice:c}));setStatus('D102','accepted')};
const setStatus=async(id:string,s:Donor['status'])=>{
if(s==='confirmed'&&request){const token=getAccessToken();try{await hospitalService.confirmDonation(request.id,id)}catch(error){if(getAccessToken()===token){setToast(apiErrorMessage(error));setTimeout(()=>setToast(''),3500)}return}if(getAccessToken()!==token)return}
setDonors(ds=>ds.map(x=>x.id===id?{...x,status:s}:x));
if(s==='notified'){notify(`Emergency request sent to Donor #${id}`,'hospital');notify(`Emergency blood request: ${request?.group} ${request?.component}, ${request?.units} units`,'donor')}
if(s==='accepted')notify(`Donor #${id} accepted the request`,'hospital');if(s==='idle')notify(`Donor #${id} declined`,'hospital');
if(s==='confirmed'&&request){const now=new Date();setDon(n=>n+1);setReqs(l=>l.map(x=>x.id===request.id?{...x,status:'Fulfilled'}:x));setHistory(h=>[{date:fmtDate(now),place:request.hospital,units:request.units},...h]);
setD(x=>({...x,last:now,total:x.total+1,benefit:x.choice==='blood'?{units:request.units,issued:0,validUntil:new Date(+now+policy.validityMonths*30.4*DAY)}:x.benefit,reward:x.choice==='reward'?{amount:policy.reward,status:'Eligible'}:x.reward}));
notify('Donation verified. Your selected benefit is now active.','donor');notify(`Donation from Donor #${id} recorded`,'hospital')}};
const claimBenefit=()=>{if(!d.benefit||d.benefit.issued>=d.benefit.units)return;setD(x=>({...x,benefit:{...x.benefit!,issued:x.benefit!.issued+1}}));notify('Blood request sent to City Care Blood Bank','donor');notify('Donor benefit request: 1 unit O-','bank')};
return <C.Provider value={{organization,refreshOrganization,applyOrganization,publicReqs,addPublicReq,resolvePublic,reqs,requestsLoading,requestsError,refreshRequests,matches,matchesLoading,matchesError,refreshMatches,cancelRequest,verified,pending,verifyOrg,profile,setProfile,role,setRole,logout,request,donors,donations,notes,unreadNotificationCount,notificationsLoading,notificationsError,refreshNotifications,read,readAll,toast,matching:flow.donors==='ranking'||matchesLoading,flow,inventory:inv,policy,history,reqAt,allocs,alloc,donor,create,setStatus,notify,bankDecide,updateStock,donorAccept,setDonorAvail:v=>setD(x=>({...x,available:v})),claimBenefit,setPolicy}}>{children}</C.Provider>}
