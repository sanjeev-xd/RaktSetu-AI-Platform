import {useState,useEffect} from 'react';import {Link} from 'react-router-dom';import axios from 'axios';import {BadgeCheck,Gift,Droplet} from 'lucide-react';import {ConfirmationModal,EmptyState,LoadingSkeleton,Modal,StatusBadge,useDelay} from '../components/ui';import {useStore,fmtDate,Choice} from '../store';
import { donorService, type BackendDonorProfile, type BackendDonorRequest } from '../services/donorService';
import { canAcceptDonorRequest, donorGroupLabel, donorRequestLabel, donorVerificationMessage, isDonorRequestActive } from '../services/donorMapping';
import { USE_MOCKS } from '../services/api';
import { apiErrorMessage } from '../services/apiErrors';
function DemoDonorHome(){const {donors,request,setStatus,donor,donorAccept,policy,reqAt}=useStore(),mine=donors.find(d=>d.id==='D102'),[ask,setAsk]=useState(false),[step,setStep]=useState(0),[ok,setOk]=useState(false),[t,setT]=useState(Date.now());useEffect(()=>{const i=setInterval(()=>setT(Date.now()),15000);return()=>clearInterval(i)},[]);const left=Math.max(0,30-Math.floor((t-reqAt)/60000));
const rem=donor.benefit?donor.benefit.units-donor.benefit.issued:0,pick=(c:Choice)=>{setStep(0);setOk(false);donorAccept(c)};
return <div className="max-w-3xl"><h1 className="flex flex-wrap items-center gap-2 text-3xl font-semibold">Donor #D102 <span className="flex items-center gap-1 rounded-full bg-green-50 px-2 py-0.5 font-sans text-xs text-green-700"><BadgeCheck size={14}/>Verified donor</span></h1>
<div className="my-4 grid grid-cols-2 gap-3 md:grid-cols-5">{[['Donation status',donor.cooling?'Temporarily ineligible':'Eligible to donate'],['Last donation',fmtDate(donor.last)],['Next eligible',fmtDate(donor.next)],['Total donations',donor.total],['Available benefit',rem+' units']].map(([l,v])=><div key={l} className="card p-4"><p className="text-xs text-navy/60">{l}</p><p className={`font-medium ${l==='Donation status'?(donor.cooling?'text-red':'text-green-700'):''}`}>{v}</p></div>)}</div>
{donor.cooling&&<div className="card mb-4 border-amber-300 bg-amber-50"><p className="font-medium">Donation cooldown</p><p className="text-sm">You recently donated blood and are not eligible for another donation yet. Next eligible date: {fmtDate(donor.next)} ({donor.daysLeft} days remaining). The interval follows the configured blood-bank protocol.</p></div>}
<h2 className="mb-3 text-xl">Emergency requests near you</h2>
<ConfirmationModal open={ask} title="Decline this request?" body="The hospital will be told you can’t donate this time." confirmLabel="Decline" onConfirm={()=>setStatus('D102','idle')} onClose={()=>setAsk(false)}/>
{mine&&request&&mine.status==='notified'?<div className="card border-red/40"><p className="text-sm font-medium text-red">🚨 {request.urgency} BLOOD REQUEST</p><p className="mt-1 text-lg">{request.group} · {request.component} · {request.units} units</p><p className="text-sm text-navy/60">{request.hospital} · {mine.km} km away · {left>0?`expires in ${left} min`:'request expired'} (your exact location is never shared)</p>
<div className="mt-4 flex gap-2"><button className="btn-p" disabled={donor.cooling||left===0} onClick={()=>setStep(1)}>Accept request</button><button className="btn-s" onClick={()=>setAsk(true)}>Decline</button></div>{donor.cooling&&<p className="mt-2 text-xs text-red">You are in the donation cooldown period.</p>}</div>
:mine?.status==='accepted'?<div className="card"><p className="font-medium">Request accepted</p><p className="text-sm text-navy/60">The hospital or blood bank will verify your eligibility. Your benefit activates only after the donation is completed and confirmed.</p></div>
:<EmptyState title="No emergency requests nearby" body="Requests sent to you by hospitals appear here."/>}
{request&&<><Modal open={step===1} onClose={()=>setStep(0)} title="Confirm donation"><p className="mb-3 text-sm">You are about to accept this emergency blood donation request.</p><dl className="mb-3 grid grid-cols-2 gap-2 text-sm">{[['Blood group',request.group],['Component',request.component],['Units',request.units],['Hospital',request.hospital],['Distance',(mine?.km??'')+' km'],['Urgency',request.urgency]].map(([k,v])=><div key={k}><dt className="text-navy/60">{k}</dt><dd className="font-medium">{v}</dd></div>)}</dl>
<label className="flex gap-2 text-xs"><input type="checkbox" checked={ok} onChange={e=>setOk(e.target.checked)}/>I confirm that I am currently eligible to donate and understand that final medical eligibility will be determined by the blood bank or a medical professional.</label>
<div className="mt-4 flex justify-end gap-2"><button className="btn-s" onClick={()=>setStep(0)}>Cancel</button><button className="btn-p" disabled={!ok} onClick={()=>setStep(2)}>Confirm &amp; continue</button></div></Modal>
<Modal open={step===2} onClose={()=>setStep(0)} title="Choose your post-donation benefit"><div className="grid gap-3 sm:grid-cols-2">
<button className="card text-left hover:border-red" onClick={()=>pick('reward')}><Gift className="mb-2 text-red"/><p className="font-medium">Platform reward</p><p className="text-sm text-navy/70">An eligible reward after successful completion and verification of the donation.</p><p className="mt-2 font-serif text-2xl">₹{policy.reward}</p></button>
<button className="card text-left hover:border-red" onClick={()=>pick('blood')}><Droplet className="mb-2 text-red"/><p className="font-medium">Blood access benefit</p><p className="text-sm text-navy/70">Eligibility to request up to {request.units} units from an affiliated blood bank for {policy.validityMonths} months.</p><p className="mt-2 text-sm">Up to {request.units} units</p></button></div>
<p className="mt-3 text-xs text-navy/60">Benefits are subject to verification, availability and applicable blood-bank and regulatory policies. Blood availability is not guaranteed.</p></Modal></>}</div>}
function LiveDonorHome(){
  const {unreadNotificationCount,notes}=useStore();
  const [profile,setProfile]=useState<BackendDonorProfile|null>(null),[profileMissing,setProfileMissing]=useState(false),[requests,setRequests]=useState<BackendDonorRequest[]>([]),[loading,setLoading]=useState(true),[error,setError]=useState(''),[busy,setBusy]=useState('');
  const refresh=async()=>{setLoading(true);setError('');const [profileResult,requestsResult]=await Promise.allSettled([donorService.profile(),donorService.requests()]);
    if(profileResult.status==='fulfilled'){setProfile(profileResult.value);setProfileMissing(false)}
    else if(axios.isAxiosError(profileResult.reason)&&profileResult.reason.response?.status===404){setProfile(null);setProfileMissing(true)}
    else setError(apiErrorMessage(profileResult.reason));
    if(requestsResult.status==='fulfilled')setRequests(requestsResult.value);
    else if (!(axios.isAxiosError(requestsResult.reason) && requestsResult.reason.response?.status===404 &&
      profileResult.status==='rejected' && axios.isAxiosError(profileResult.reason) && profileResult.reason.response?.status===404))
      setError(current=>current||apiErrorMessage(requestsResult.reason));
    setLoading(false)};
  useEffect(()=>{void refresh()},[]);
  const decide=async(id:string,status:'ACCEPTED'|'REJECTED')=>{
    const shareContact = import.meta.env?.MODE === 'pilot' && status === 'ACCEPTED';
    if (shareContact) {
      const request = requests.find(item => item.id === id);
      if (!request || !window.confirm(`Accept ${request.requestCode} and share your name and phone number with ${request.hospital}? The hospital will also see them after completion. Cancel to leave the request pending.`)) return;
    }
    setBusy(id);
    setError('');
    try { await donorService.respond(id,status,shareContact); await refresh(); }
    catch(e) { setError(apiErrorMessage(e)); }
    finally { setBusy(''); }
  };
  if(loading)return <div className="max-w-3xl space-y-3" aria-busy="true"><LoadingSkeleton n={3}/></div>;
  if(error&&!profile&&!profileMissing)return <div className="card max-w-2xl"><h1 className="text-2xl font-semibold">Donor dashboard</h1><p role="alert" className="mt-3 text-sm text-red">{error}</p><button className="btn-s mt-3" onClick={()=>void refresh()}>Retry</button></div>;
  const pending=requests.filter(r=>r.status==='PENDING');
  return <div className="dashboard"><h1 className="flex items-center gap-2 text-3xl font-semibold">Donor dashboard {profile?.verificationStatus==='APPROVED'&&<BadgeCheck size={18} className="text-green-700"/>}</h1>
    {profile && !error && !loading && <div className="donor-intro">
      <section className="donor-banner">
        <p className="eyebrow">Donor network</p>
        <h2 className="mt-2 text-2xl font-semibold">{pending.length} pending {pending.length===1?'request':'requests'}</h2>
        <a className="btn-p mt-4" href="#donation-requests">View requests →</a>
      </section>
      <Link to="/app/profile" className="donor-pass">
        <span className="flex items-center gap-2 font-semibold"><Droplet size={19}/> RaktSetu AI</span>
        <strong className="text-xl">{profile.name}</strong>
        <span className="flex flex-wrap justify-between gap-2">{profile.city} <b>{donorGroupLabel(profile.bloodGroup)}</b></span>
      </Link>
    </div>}
    <Link to="/app/notifications" className="card my-4 block"><p className="font-medium">Alerts · {unreadNotificationCount} unread</p><p className="mt-1 text-sm text-navy/60">{notes[0]?.title ? `${notes[0].title}: ${notes[0].text}` : 'No new alerts.'}</p></Link>
    {error&&<p role="alert" className="my-3 text-sm text-red">{error}</p>}
    {profileMissing&&<div className="card my-4 border-amber-300 bg-amber-50"><p className="font-medium">Create your donor profile</p><p className="mt-1 text-sm">Set up your donor profile to view eligibility and receive relevant requests.</p><Link className="btn-p mt-3 inline-block" to="/app/profile">Create Donor Profile</Link></div>}
    {profile&&<div className={`card mb-4 border ${profile.verificationStatus==='APPROVED'?'border-green-200 bg-green-50':profile.verificationStatus==='REJECTED'?'border-red-200 bg-red-50':'border-amber-300 bg-amber-50'}`}><p className="font-medium">Donor profile verification: {profile.verificationStatus}</p><p className="mt-1 text-sm">{donorVerificationMessage(profile)}</p>{profile.verificationStatus!=='APPROVED'&&<Link className="mt-2 inline-block text-sm underline" to="/app/profile">Review donor profile</Link>}</div>}
    {profile&&<div className="my-4 grid grid-cols-2 gap-3 md:grid-cols-4">{[['Blood group',donorGroupLabel(profile.bloodGroup)],['Availability',profile.availability],['Last donation',profile.lastDonationDate??'Not recorded'],['Next eligible',profile.nextEligibleDate??'No previous donation']].map(([k,v])=><div className="card" key={k}><p className="text-xs text-navy/60">{k}</p><p className="font-medium">{v}</p></div>)}</div>}
    {profile&&(!profile.donationIntervalPassed||profile.availability!=='AVAILABLE')&&<div className="card mb-4 border-amber-300 bg-amber-50"><p className="font-medium">{!profile.donationIntervalPassed?'Donation cooldown':'Donor availability is off'}</p><p className="mt-1 text-sm">{!profile.donationIntervalPassed?`You cannot accept a donation request until ${profile.nextEligibleDate??'your next eligible date'}.`:"Your profile is marked unavailable. Change availability in Profile before accepting a request."}</p>{profile.availability!=='AVAILABLE'&&<Link className="mt-2 inline-block text-sm underline" to="/app/profile">Update availability</Link>}</div>}
    <h2 id="donation-requests" className="mb-3 text-xl">Donation requests</h2>{pending.length===0&&<div className="card mb-3 text-sm text-navy/60">No pending donation requests.</div>}
    <div className="space-y-3">{requests.map(r=><article className="card" key={r.id}><div className="flex flex-wrap items-center justify-between gap-2"><h3 className="font-medium">{r.requestCode} · {donorGroupLabel(r.group)} {r.component}</h3><StatusBadge s={donorRequestLabel(r.status)}/></div><p className="mt-2 text-sm">{r.units} units · {r.urgency} · {r.city}</p><p className="text-sm text-navy/60">{r.hospital} · received {new Date(r.createdAt).toLocaleString()}</p>{r.status==='PENDING'&&!isDonorRequestActive(r)&&<p className="mt-3 text-sm text-navy/60">This blood request is closed. You can no longer accept or decline it.</p>}{r.status==='PENDING'&&isDonorRequestActive(r)&&<div className="mt-3 flex gap-2"><button className="btn-p" disabled={!!busy||!canAcceptDonorRequest(profile,r)} onClick={()=>void decide(r.id,'ACCEPTED')}>{busy===r.id?'Updating…':'Accept'}</button><button className="btn-s" disabled={!!busy} onClick={()=>void decide(r.id,'REJECTED')}>Decline</button></div>}{r.status==='ACCEPTED'&&<p className="mt-2 text-xs text-navy/60">You consented to share contact details with the hospital. A qualified professional must determine medical eligibility.</p>}</article>)}</div>
    <p className="mt-4 text-xs text-navy/60">Showing requests and donation history from your account. Eligibility filters do not replace clinical assessment.</p>
  </div>;
}
export function DonorHome(){return USE_MOCKS?<DemoDonorHome/>:<LiveDonorHome/>;}

function DemoBenefits(){const {donor,claimBenefit,inventory}=useStore(),[open,setOpen]=useState(false),b=donor.benefit;
return <div className="max-w-2xl"><h1 className="mb-4 text-3xl font-semibold">Benefits &amp; rewards</h1>
{!b&&!donor.reward&&<EmptyState title="No active blood benefits" body="Choose a benefit when you accept a request. It activates once your donation is verified."/>}
{b&&<div className="card mb-4"><div className="flex justify-between"><p className="font-medium">🩸 Blood access benefit</p><StatusBadge s={b.issued>=b.units?'Open':'Fulfilled'}/></div>
<dl className="my-3 grid grid-cols-2 gap-3 text-sm sm:grid-cols-4">{[['Available',b.units],['Issued',b.issued],['Remaining',b.units-b.issued],['Valid until',fmtDate(b.validUntil)]].map(([k,v])=><div key={k}><dt className="text-navy/60">{k}</dt><dd className="font-medium">{v}</dd></div>)}</dl>
<button className="btn-p" disabled={b.issued>=b.units} onClick={()=>setOpen(true)}>Request blood</button><p className="mt-2 text-xs text-navy/60">Subject to availability and applicable blood-bank policies.</p></div>}
{donor.reward&&<div className="card"><p className="font-medium">💰 Platform reward</p><p className="font-serif text-2xl">₹{donor.reward.amount}</p><p className="text-sm text-navy/60">Status: {donor.reward.status}. Subject to verification and applicable policies.</p></div>}
<Modal open={open} onClose={()=>setOpen(false)} title="Affiliated blood banks"><div className="card flex items-center justify-between"><div><p className="font-medium">City Care Blood Bank</p><p className="text-sm text-navy/60">O− available: {inventory['O-'].rbc} units · 3.2 km</p></div><button className="btn-p" onClick={()=>{claimBenefit();setOpen(false)}}>Request</button></div></Modal></div>}
export function Benefits(){return USE_MOCKS?<DemoBenefits/>:<div className="max-w-2xl"><h1 className="mb-4 text-3xl font-semibold">Benefits &amp; rewards</h1><div className="card"><p className="font-medium">Live benefits are unavailable.</p><p className="mt-1 text-sm text-navy/60">Benefits and reward balances are not connected to a persisted backend API. No demo benefits or inventory are shown.</p></div></div>}
export function Notifications(){
  const {notes,read,readAll,refreshNotifications,notificationsLoading,notificationsError,unreadNotificationCount}=useStore();
  const [actionError,setActionError]=useState('');
  const markOne=async(id:string|number)=>{setActionError('');try{await read(id)}catch(e){setActionError(apiErrorMessage(e))}};
  const markAll=async()=>{setActionError('');try{await readAll()}catch(e){setActionError(apiErrorMessage(e))}};
  if(notificationsLoading&&notes.length===0)return <div className="max-w-xl space-y-3" aria-busy="true"><LoadingSkeleton n={3}/></div>;
  return <div className="max-w-xl"><div className="mb-4 flex items-center justify-between gap-3"><div><h1 className="text-3xl font-semibold">Alerts</h1><p className="text-sm text-navy/60">{unreadNotificationCount} unread</p></div><div className="flex gap-2"><button className="btn-s" disabled={notificationsLoading} onClick={()=>void refreshNotifications().catch(()=>undefined)}>Refresh</button><button className="btn-p" disabled={!unreadNotificationCount} onClick={()=>void markAll()}>Mark all read</button></div></div>
    {(notificationsError||actionError)&&<p role="alert" className="mb-3 rounded bg-red-50 p-3 text-sm text-red">{actionError||notificationsError}</p>}
    {notes.length===0?<div className="card text-sm text-navy/60">You’re all caught up. No notifications yet.</div>:<ul className="space-y-2">{notes.map(n=><li key={n.id} className={`card flex items-start justify-between gap-3 py-3 ${n.unread?'border-l-4 border-red':''}`}><div className="flex items-start gap-3">{n.unread&&<span aria-label="Unread" className="mt-1.5 h-2 w-2 shrink-0 rounded-full bg-red"/>}<div><p className="font-medium">{n.title}</p><p className="mt-1 text-sm">{n.text}</p><p className="mt-1 text-xs text-navy/50">{n.time}{n.relatedRequestId?` · ${n.relatedRequestId}`:''}</p></div></div>{n.unread&&<button className="btn-s shrink-0 text-xs" onClick={()=>void markOne(n.id)}>Mark read</button>}</li>)}</ul>}
  </div>;
}
