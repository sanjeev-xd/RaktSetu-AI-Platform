import { useEffect, useState } from 'react';
import { useNavigate } from 'react-router-dom';
import { AlertTriangle, Loader2 } from 'lucide-react';
import { ConfirmationModal, EmptyState, LoadingSkeleton, StatusBadge } from '../components/ui';
import { useStore } from '../store';
import { type Urgency } from '../services/requestService';
import { hospitalService } from '../services/hospitalService';
import { apiErrorMessage } from '../services/apiErrors';
import { USE_MOCKS } from '../services/api';
import { matchingService, type DonorMatchResult, type HospitalDonorRequest } from '../services/matchingService';

const groups = ['O-', 'O+', 'A-', 'A+', 'B-', 'B+', 'AB-', 'AB+'];
const components = ['RBC', 'Plasma', 'Platelets'];

export function CreateRequest() {
  const { create, matching, profile, setProfile } = useStore();
  const navigate = useNavigate();
  const [step, setStep] = useState(0);
  const [form, setForm] = useState({ group: 'O-', component: 'RBC', units: 2, hospital: 'City Care Hospital', city: 'Pune', urgency: 'CRITICAL' as Urgency });
  const [error, setError] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const [loadingProfile, setLoadingProfile] = useState(!USE_MOCKS && !profile);
  const titles = ['Blood requirement', 'Urgency', 'Location', 'Confirm'];

  useEffect(() => {
    if (USE_MOCKS || profile) return;
    let active = true;
    hospitalService.profile().then((hospitalProfile) => {
      if (!active) return;
      setProfile({ name: hospitalProfile.hospitalName, bg: '', city: hospitalProfile.city, verified: hospitalProfile.verified, address: hospitalProfile.address, registrationNumber: hospitalProfile.registrationNumber });
      setError('');
    }).catch((requestError: unknown) => {
      if (active) setError(apiErrorMessage(requestError));
    }).finally(() => { if (active) setLoadingProfile(false); });
    return () => { active = false; };
  }, [profile, setProfile]);

  const set = (key: keyof typeof form, value: string | number) => setForm((current) => ({ ...current, [key]: value }));
  const next = () => {
    if (step === 0 && (!Number.isInteger(form.units) || form.units < 1 || form.units > 10)) {
      setError('Enter a whole number between 1 and 10 units.');
      return;
    }
    if (step === 2 && !USE_MOCKS && !profile) {
      setError('A hospital profile is required before creating a request.');
      return;
    }
    setError('');
    setStep((current) => current + 1);
  };

  const submit = async () => {
    if (submitting || loadingProfile || matching) return;
    if (!USE_MOCKS && !profile) {
      setError('Load or create a hospital profile before submitting this request.');
      return;
    }
    if (!USE_MOCKS && profile?.verified !== true) {
      setError('Your hospital profile must be verified by an administrator before creating requests.');
      return;
    }
    setSubmitting(true);
    setError('');
    try {
      await create({ ...form, hospital: USE_MOCKS ? form.hospital : profile!.name, city: USE_MOCKS ? form.city : profile!.city });
      navigate('/app/status');
    } catch (requestError) {
      setError(apiErrorMessage(requestError));
    } finally {
      setSubmitting(false);
    }
  };

  const verified = USE_MOCKS || profile?.verified === true;
  return <div className="max-w-xl"><h1 className="text-3xl font-semibold">Create blood request</h1><p className="mb-4 text-sm text-navy/60">Step {step + 1} of 4 · {titles[step]}</p>
    <div className="card space-y-4" aria-busy={submitting || loadingProfile}>
      {loadingProfile && <div><LoadingSkeleton n={1} /><p className="text-sm text-navy/60">Loading your hospital profile…</p></div>}
      {!USE_MOCKS && profile && <p className={`rounded-lg p-3 text-sm ${profile.verified ? 'bg-green-50 text-green-800' : 'bg-amber-50 text-amber-800'}`}>{profile.verified ? 'Verified hospital profile loaded.' : 'Your hospital profile is awaiting verification. Requests are blocked until an administrator verifies it.'}</p>}
      {step === 0 && <>
        <label className="block text-sm">Blood group<select className="inp mt-1" value={form.group} onChange={(event) => set('group', event.target.value)}>{groups.map((group) => <option key={group}>{group}</option>)}</select></label>
        <label className="block text-sm">Component<select className="inp mt-1" value={form.component} onChange={(event) => set('component', event.target.value)}>{components.map((component) => <option key={component}>{component}</option>)}</select></label>
        <label className="block text-sm">Units required<input type="number" min={1} max={10} step={1} className="inp mt-1" value={form.units} onChange={(event) => set('units', Number(event.target.value))} /></label>
      </>}
      {step === 2 && <>
        <label className="block text-sm">Hospital<input className="inp mt-1" readOnly={!USE_MOCKS} value={USE_MOCKS ? form.hospital : profile?.name ?? ''} onChange={(event) => set('hospital', event.target.value)} /></label>
        <label className="block text-sm">City<input className="inp mt-1" readOnly={!USE_MOCKS} value={USE_MOCKS ? form.city : profile?.city ?? ''} onChange={(event) => set('city', event.target.value)} /></label>
      </>}
      {step === 1 && <fieldset><legend className="mb-2 text-sm">Urgency</legend><div className="grid grid-cols-3 gap-2">{(['NORMAL', 'URGENT', 'CRITICAL'] as Urgency[]).map((urgency) => <button type="button" key={urgency} aria-pressed={form.urgency === urgency} onClick={() => set('urgency', urgency)} className={`rounded-lg border p-3 text-sm font-medium ${form.urgency === urgency ? 'border-red bg-red-50 text-red' : 'border-navy/20'}`}>{urgency}</button>)}</div></fieldset>}
      {step === 3 && <><dl className="grid grid-cols-2 gap-2 text-sm">{Object.entries({ ...form, hospital: USE_MOCKS ? form.hospital : profile?.name ?? '', city: USE_MOCKS ? form.city : profile?.city ?? '' }).map(([key, value]) => <div key={key}><dt className="text-navy/60">{key}</dt><dd className="font-medium">{String(value)}</dd></div>)}</dl>
        {form.urgency === 'CRITICAL' && <p className="flex gap-2 rounded-lg bg-red-50 p-3 text-sm text-red"><AlertTriangle size={18} />Critical urgency is submitted as an emergency request.</p>}
      </>}
      {error && <p role="alert" className="text-sm text-red">{error}</p>}
      <div className="flex justify-between">{step > 0 ? <button type="button" className="btn-s" disabled={submitting} onClick={() => { setError(''); setStep((current) => current - 1); }}>Back</button> : <span />}{step < 3 ? <button type="button" className="btn-p" disabled={loadingProfile || (!USE_MOCKS && step === 2 && !profile)} onClick={next}>Continue</button> : <button type="button" className="btn-p" disabled={submitting || loadingProfile || matching || !verified} onClick={submit}>{submitting ? <><Loader2 className="animate-spin" size={16} />Submitting…</> : 'Create request'}</button>}</div>
    </div>
  </div>;
}

function DemoDonors() {
  const { donors, request, matching, setStatus } = useStore();
  const [ask, setAsk] = useState<null | { id: string; to: 'notified' | 'confirmed' }>(null);
  if (matching) return <div className="space-y-3" aria-busy><LoadingSkeleton n={3} /><p className="text-sm text-navy/60">AI is ranking eligible donors…</p></div>;
  if (!request) return <EmptyState title="No active request" body="Create a request to see ranked donors." />;
  if (!donors.length) return <EmptyState title="No donor matching yet" body="Donor matching starts only when blood-bank stock can’t cover the request." />;
  return <div className="max-w-3xl"><h1 className="text-3xl font-semibold">AI recommended donors</h1><p className="mb-4 text-sm text-navy/60">{request.group} · {request.component} · {request.units} units · <StatusBadge s={request.urgency} /></p>
    <div className="space-y-3">{donors.map((donor, index) => <div key={donor.id} className="card"><div className="flex items-center justify-between"><p className="font-medium">#{index + 1} Donor #{donor.id}</p><p className="font-serif text-2xl text-red">{donor.score}%</p></div><div className="my-3 h-1.5 rounded bg-navy/10"><div className="h-full rounded bg-red" style={{ width: `${donor.score}%` }} /></div><p className="text-sm text-navy/70">Compatibility {donor.compat}% · {donor.km} km · Available · Response {donor.resp}%</p><div className="mt-3">{donor.status === 'idle' && <button className="btn-p" onClick={() => setAsk({ id: donor.id, to: 'notified' })}>Send emergency request</button>}{donor.status === 'notified' && <span className="text-sm text-navy/60">Waiting for donor… (switch role to Donor to respond)</span>}{donor.status === 'accepted' && <button className="btn-p" onClick={() => setAsk({ id: donor.id, to: 'confirmed' })}>Confirm donation</button>}{donor.status === 'confirmed' && <span className="text-sm font-medium text-green-700">Donation recorded ✓</span>}</div></div>)}</div>
    <ConfirmationModal open={!!ask} danger={request.urgency === 'CRITICAL'} title={ask?.to === 'notified' ? 'Send emergency request?' : 'Confirm donation?'} body={ask?.to === 'notified' ? `Donor #${ask?.id} will be notified now. Final eligibility must be verified by the blood bank.` : `Record the donation from Donor #${ask?.id}. This updates analytics.`} confirmLabel={ask?.to === 'notified' ? 'Send request' : 'Confirm donation'} onConfirm={() => ask && setStatus(ask.id, ask.to)} onClose={() => setAsk(null)} />
  </div>;
}

function LiveDonors() {
  const { request } = useStore();
  const [matches,setMatches]=useState<DonorMatchResult[]>([]),[contacts,setContacts]=useState<HospitalDonorRequest[]>([]),[loading,setLoading]=useState(false),[error,setError]=useState(''),[busy,setBusy]=useState('');
  const refresh=async()=>{if(!request)return;setLoading(true);setError('');try{const [m,c]=await Promise.all([matchingService.donorMatches(request.id),matchingService.donorRequests(request.id)]);setMatches(m);setContacts(c)}catch(e){setError(apiErrorMessage(e))}finally{setLoading(false)}};
  useEffect(()=>{void refresh()},[request?.id]);
  const invite=async(id:string)=>{if(!request)return;setBusy(id);setError('');try{await matchingService.inviteDonor(request.id,id);await refresh()}catch(e){setError(apiErrorMessage(e))}finally{setBusy('')}};
  const complete=async(contactId:string)=>{if(!request)return;setBusy(contactId);setError('');try{await hospitalService.confirmDonation(request.id,contactId);setContacts(current=>current.map(contact=>contact.id===contactId?{...contact,status:'COMPLETED'}:contact));await refresh()}catch(e){setError(apiErrorMessage(e))}finally{setBusy('')}};
  if(!request)return <EmptyState title="No selected blood request" body="Open request history and select a saved request to load real donor matches."/>;
  return <div className="max-w-3xl"><h1 className="text-3xl font-semibold">Eligible donor matches</h1><p className="mb-4 text-sm text-navy/60">{request.id} · {request.group} · {request.component} · {request.units} units · {request.city}</p><button className="btn-s mb-3" disabled={loading} onClick={()=>void refresh()}>Refresh matches and donor responses</button>{error&&<p role="alert" className="mb-3 rounded bg-red-50 p-3 text-sm text-red">{error}</p>}
    {loading?<div className="space-y-3" aria-busy="true"><LoadingSkeleton n={3}/></div>:<>
      <h2 className="mb-2 text-xl">Matching donors</h2>{matches.length===0?<div className="card mb-4 text-sm text-navy/60">No available donors currently match this request and location.</div>:<div className="mb-5 space-y-3">{matches.map((m,i)=>{const contact=contacts.find(c=>c.donorReference===m.donorReference);return <article className="card" key={m.donorProfileId}><div className="flex items-center justify-between"><p className="font-medium">{m.donorReference} · {m.bloodGroup.replace('_',' ')}</p><span className="rounded bg-green-50 px-2 py-1 text-sm text-green-700">Compatibility {m.compatibilityScore}%</span></div><p className="mt-2 text-sm text-navy/70">{m.city}{m.distanceKm!==null?` · ${m.distanceKm} km away`:''} · eligible from {m.nextEligibleDate??'now'}</p><p className="mt-2 text-xs text-amber-800">{m.clinicalAssessmentNotice}</p>{contact?<p className="mt-2 text-sm">Contact request: <b>{contact.status}</b></p>:<button className="btn-p mt-3" disabled={!!busy} onClick={()=>void invite(m.donorProfileId)}>{busy===m.donorProfileId?'Sending…':'Send consent request'}</button>}</article>})}</div>}
      <h2 className="mb-2 text-xl">Consent and follow-up</h2>{contacts.length===0?<p className="card text-sm text-navy/60">No donor requests sent.</p>:<div className="space-y-3">{contacts.map(c=><article className="card" key={c.id}><div className="flex items-center justify-between"><p className="font-medium">{c.donorReference}</p><StatusBadge s={c.status}/></div>{c.status==='ACCEPTED'&&<p className="mt-2 text-sm">{c.donorName} · {c.donorPhone}</p>}{c.status==='COMPLETED'?<p className="mt-2 text-sm text-green-700">Donation recorded</p>:c.status==='ACCEPTED'&&<button className="btn-p mt-3" disabled={!!busy} onClick={()=>void complete(c.id)}>{busy===c.id?'Saving…':'Record completed donation'}</button>}</article>)}</div>}
    </>}</div>;
}

export function Donors(){return USE_MOCKS?<DemoDonors/>:<LiveDonors/>;}
