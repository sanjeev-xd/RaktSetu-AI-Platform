import {isAxiosError} from 'axios';import {useEffect,useRef,useState} from 'react';import {Link} from 'react-router-dom';import {BadgeCheck,Clock} from 'lucide-react';import {ConfirmationModal,EmptyState,StatusBadge} from '../components/ui';import {useStore} from '../store';import {hospitalService} from '../services/hospitalService';import {USE_MOCKS} from '../services/api';import {apiErrorMessage} from '../services/apiErrors';import {adminService,type AdminVerification} from '../services/adminService';
export function ActiveRequests(){const {reqs,request,flow,cancelRequest,requestsLoading,requestsError,refreshRequests}=useStore(),[ask,setAsk]=useState<string|null>(null),[error,setError]=useState(''),a=reqs.filter(r=>r.status==='Open'||r.status==='CREATED');
const stage:Record<string,string>={checking:'Checking blood bank inventory',pending:'Awaiting blood bank response',insufficient:'Matching donors',rejected:'Matching donors',idle:'Open'};
return <div className="max-w-3xl"><div className="mb-4 flex items-center justify-between"><h1 className="text-3xl font-semibold">Active requests</h1><button className="btn-s" disabled={requestsLoading||USE_MOCKS} onClick={()=>void refreshRequests().catch(()=>undefined)}>{requestsLoading?'Refreshing…':'Refresh'}</button></div>{requestsError&&<p role="alert" className="mb-3 rounded-lg bg-red-50 p-3 text-sm text-red">{requestsError}</p>}{error&&<p role="alert" className="mb-3 rounded-lg bg-red-50 p-3 text-sm text-red">{error}</p>}{requestsLoading?<div className="card text-sm text-navy/60">Loading saved requests…</div>:!a.length?<EmptyState title="No active requests" body="Create a blood request to see it tracked here."/>:<ul className="space-y-3">{a.map(r=><li key={r.id} className="card"><div className="flex items-center justify-between"><p className="font-medium">{r.id} · {r.group} · {r.component} · {r.units} units</p><StatusBadge s={r.urgency}/></div>
<p className="mt-1 text-sm text-navy/60">{r.hospital} · {request?.id===r.id?stage[flow.bank]:'Open'}</p><div className="mt-3 flex gap-2">{request?.id===r.id&&<Link className="btn-s" to="/app/status">Track</Link>}<button className="btn-s" onClick={()=>setAsk(r.id)}>Cancel request</button></div></li>)}</ul>}
<ConfirmationModal open={!!ask} danger title="Cancel this request?" body="Only a request in CREATED status can be cancelled." confirmLabel="Cancel request" onConfirm={async()=>{if(!ask)return;try{setError('');await cancelRequest(ask);setAsk(null)}catch(cancelError){setError(apiErrorMessage(cancelError))}}} onClose={()=>setAsk(null)}/></div>}
export function OrgProfile(){const {role,verified,notify,profile,setProfile}=useStore(),bank=role==='bank',initial=()=>({Name:USE_MOCKS?(bank?'City Care Blood Bank':'City Care Hospital'):'',Address:USE_MOCKS?'12 Hospital Road':'',City:USE_MOCKS?'Pune':'',Phone:USE_MOCKS?'+91 20•••• 5500':'',Email:USE_MOCKS?'contact@example.org':'','Registration / licence no.':USE_MOCKS?'DEMO-LIC-0001':''}),[fields,setFields]=useState(initial),[realVerified,setRealVerified]=useState<boolean|null>(null),[loading,setLoading]=useState(!USE_MOCKS),[error,setError]=useState('');
useEffect(()=>{if(USE_MOCKS)return;let active=true;const load=bank?hospitalService.bloodBankProfile():hospitalService.profile();load.then((data:any)=>{if(!active)return;const name=bank?data.name:data.hospitalName;setFields({Name:name??'',Address:data.address??'',City:data.city??'',Phone:data.phone??'',Email:data.email??'','Registration / licence no.':data.registrationNumber??''});setRealVerified(Boolean(data.verified));if(!bank)setProfile({name:name??'',bg:'',city:data.city??'',verified:Boolean(data.verified),address:data.address??'',registrationNumber:data.registrationNumber??''});}).catch((loadError:unknown)=>{if(active)setError(apiErrorMessage(loadError))}).finally(()=>{if(active)setLoading(false)});return()=>{active=false}},[bank,setProfile]);
const isVerified=USE_MOCKS?(bank?verified.bank:verified.hospital):realVerified===true;
return <div className="max-w-xl"><h1 className="flex flex-wrap items-center gap-2 text-3xl font-semibold">{bank?'Blood bank':'Hospital'} profile {isVerified?<span className="flex items-center gap-1 rounded-full bg-green-50 px-2 py-0.5 font-sans text-xs text-green-700"><BadgeCheck size={14}/>Verified</span>:<span className="flex items-center gap-1 rounded-full bg-amber-50 px-2 py-0.5 font-sans text-xs text-amber-700"><Clock size={14}/>{loading?'Loading verification…':'Pending verification'}</span>}</h1>
{loading&&<p className="mt-3 text-sm text-navy/60">Loading your organisation profile…</p>}{error&&<p role="alert" className="mt-3 rounded-lg bg-red-50 p-3 text-sm text-red">{error}</p>}
<div className="card mt-4 grid gap-3 sm:grid-cols-2">{Object.entries(fields).map(([key,value])=><label key={key} className="text-sm">{key}<input className="inp mt-1" value={value} readOnly={!USE_MOCKS} onChange={event=>setFields({...fields,[key]:event.target.value})}/></label>)}{USE_MOCKS&&<button className="btn-p sm:col-span-2" onClick={()=>notify('Profile saved')}>Save changes</button>}</div>
<p className="mt-3 text-xs text-navy/60">Verification is completed by a platform administrator after reviewing registration details.</p></div>}
function MockVerification(){const {pending,verifyOrg}=useStore(),[ask,setAsk]=useState<null|{id:string;name:string;ok:boolean}>(null);
return <div className="max-w-2xl"><h1 className="mb-4 text-3xl font-semibold">Verification queue</h1>{!pending.length?<EmptyState title="No pending verifications" body="New hospitals and blood banks appear here for review."/>:<ul className="space-y-3">{pending.map(p=><li key={p.id} className="card flex flex-wrap items-center justify-between gap-2"><div><p className="font-medium">{p.name}</p><p className="text-sm text-navy/60">{p.type} · {p.city}</p></div><div className="flex gap-2"><button className="btn-p" onClick={()=>setAsk({id:p.id,name:p.name,ok:true})}>Verify</button><button className="btn-s" onClick={()=>setAsk({id:p.id,name:p.name,ok:false})}>Reject</button></div></li>)}</ul>}
<ConfirmationModal open={!!ask} title={ask?.ok?'Verify organisation?':'Reject verification?'} body={`${ask?.name}: this decision is recorded in the audit log.`} confirmLabel={ask?.ok?'Verify':'Reject'} onConfirm={()=>ask&&verifyOrg(ask.id,ask.ok)} onClose={()=>setAsk(null)}/></div>}

export function Verification(){return USE_MOCKS?<MockVerification/>:<RealVerification/>}
function RealVerification() {
const [items, setItems] = useState<AdminVerification[]>([]);
const [type, setType] = useState<'ALL' | AdminVerification['type']>('ALL');
const [status, setStatus] = useState<AdminVerification['status']>('PENDING');
const [searchInput, setSearchInput] = useState('');
const [search, setSearch] = useState('');
const [page, setPage] = useState(0);
const [pages, setPages] = useState(0);
const [loading, setLoading] = useState(true);
const [loadError, setLoadError] = useState('');
const [error, setError] = useState('');
const [notice, setNotice] = useState('');
const [reason, setReason] = useState('');
const [target, setTarget] = useState<AdminVerification | null>(null);
const [deciding, setDeciding] = useState(false);
const latestLoad = useRef(0);

const load = async () => {
  const request = ++latestLoad.current;
  setLoading(true);
  setLoadError('');
  try {
    const result = await adminService.verifications({type, search, status, page, size: 20});
    if (request !== latestLoad.current) return;
    const lastPage = Math.max(0, result.totalPages - 1);
    if (page > lastPage) {
      setPage(lastPage);
      return;
    }
    setItems(result.content);
    setPages(result.totalPages);
  } catch (error) {
    if (request !== latestLoad.current) return;
    setItems([]);
    setPages(0);
    setLoadError(apiErrorMessage(error));
  } finally {
    if (request === latestLoad.current) setLoading(false);
  }
};

useEffect(() => {
  void load();
  return () => { latestLoad.current++; };
}, [type, search, status, page]);

const decide = async (record: AdminVerification, approve: boolean) => {
  if (deciding) return;
  setNotice('');
  setError('');
  if (!approve && !reason.trim()) {
    setError('Enter a reason for rejecting this verification.');
    return;
  }
  setDeciding(true);
  try {
    await adminService.decideVerification(record.type, record.profileId, approve ? 'approve' : 'reject', reason, record.reviewRevision);
    setNotice(approve ? 'Verification approved.' : 'Verification rejected.');
    setTarget(null);
    setReason('');
    load();
  } catch (error) {
    if (record.type === 'DONOR' && isAxiosError(error) && error.response?.status === 409) {
      setTarget(null);
      setReason('');
      load();
      setError('The donor review changed. Review the refreshed queue before making another decision.');
    } else {
      setError(apiErrorMessage(error));
    }
  } finally {
    setDeciding(false);
  }
};
return <div className="max-w-4xl">
  <h1 className="mb-4 text-3xl font-semibold">Verification management</h1>
  <form className="mb-3 flex flex-wrap items-end gap-3" onSubmit={event => {
    event.preventDefault();
    const nextSearch = searchInput.trim();
    if (search === nextSearch && page === 0) {
      void load();
      return;
    }
    setPage(0);
    setSearch(nextSearch);
  }}>
    <label className="text-sm">Profile type
      <select className="inp mt-1 block py-2" value={type} disabled={deciding || !!target}
        onChange={event => { setPage(0); setType(event.target.value as typeof type); }}>
        <option value="ALL">All profiles</option><option value="DONOR">Donors</option>
        <option value="HOSPITAL">Hospitals</option><option value="BLOOD_BANK">Blood banks</option>
      </select>
    </label>
    <label className="text-sm">Status
      <select className="inp mt-1 block py-2" value={status} disabled={deciding || !!target}
        onChange={event => { setPage(0); setStatus(event.target.value as typeof status); }}>
        <option value="PENDING">Pending</option><option value="APPROVED">Approved</option><option value="REJECTED">Rejected</option>
      </select>
    </label>
    <label className="min-w-0 grow text-sm">Search name, email or city
      <input className="inp mt-1 w-full py-2" type="search" value={searchInput} disabled={deciding || !!target}
        onChange={event => setSearchInput(event.target.value)} />
    </label>
    <button className="btn-s" type="submit" disabled={deciding || !!target}>Search</button>
    <button className="btn-s" type="button" onClick={() => void load()} disabled={loading || deciding || !!target}>Refresh</button>
  </form>
  {notice && <p className="mb-3 rounded-lg bg-green-50 p-3 text-sm text-green-800">{notice}</p>}
  {error && <p role="alert" className="mb-3 rounded-lg bg-red-50 p-3 text-sm text-red">{error}</p>}
  {loadError && <p role="alert" className="mb-3 rounded-lg bg-red-50 p-3 text-sm text-red">{loadError}</p>}
{loading?<div className="card" role="status">Loading verification records…</div>:loadError?null:!items.length?<EmptyState title="No verification records" body={`No ${status.toLowerCase()} profiles match the current filters.`}/>:<div className="space-y-3">{items.map(x=><article className="card" key={`${x.type}-${x.profileId}`}><div className="flex flex-wrap items-start justify-between gap-3"><div><h2 className="font-medium">{x.name} <span className="text-xs text-navy/50">{x.type.replace('_',' ')}</span></h2><p className="text-sm text-navy/60">{x.city}{x.registrationNumber && ` · Reg. ${x.registrationNumber}`}</p><p className="mt-1 text-xs text-navy/50">{x.email} · submitted {new Date(x.createdAt).toLocaleDateString()}</p></div><span className="rounded-full bg-navy/5 px-3 py-1 text-xs">{x.status}</span></div><p className="mt-2 text-sm">{x.address}</p>{x.rejectionReason&&<p className="mt-1 text-sm text-red">Reason: {x.rejectionReason}</p>}{(x.type==='DONOR'?x.status==='PENDING':x.status!=='APPROVED')&&<div className="mt-3 flex gap-2"><button className="btn-p" disabled={deciding} onClick={()=>void decide(x,true)}>Approve</button><button className="btn-s" disabled={deciding} onClick={()=>{setTarget(x);setReason('')}}>Reject</button></div>}</article>)}</div>}
<div className="mt-3 flex justify-end gap-2"><button className="btn-s" disabled={page<=0||loading||deciding||!!target} onClick={()=>setPage(p=>p-1)}>Previous</button><span className="self-center text-sm">Page {page+1} of {Math.max(1,pages)}</span><button className="btn-s" disabled={page+1>=pages||loading||deciding||!!target} onClick={()=>setPage(p=>p+1)}>Next</button></div>{target&&<div className="fixed inset-0 z-50 grid place-items-center bg-navy/50 p-4"><div className="card w-full max-w-md"><h2 className="font-medium">Reject {target.name}?</h2><label className="mt-3 block text-sm">Reason<textarea className="inp mt-1 min-h-24" value={reason} maxLength={500} onChange={e=>setReason(e.target.value)}/></label><div className="mt-4 flex justify-end gap-2"><button className="btn-s" onClick={()=>setTarget(null)}>Cancel</button><button className="btn-p" disabled={deciding} onClick={()=>void decide(target,false)}>Reject verification</button></div></div></div>}</div>}
