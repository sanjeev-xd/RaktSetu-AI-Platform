import { useEffect, useState } from 'react';
import { BadgeCheck, CheckCircle2 } from 'lucide-react';
import { DatePicker } from '../components/ui';
import { donorService, type BackendDonorProfile } from '../services/donorService';
import { donorGroupLabel, donorVerificationMessage } from '../services/donorMapping';
import { apiErrorMessage, isMissingProfile } from '../services/apiErrors';
import { USE_MOCKS } from '../services/api';
import { useStore } from '../store';
import { Link } from 'react-router-dom';

const groups = ['O_POSITIVE','O_NEGATIVE','A_POSITIVE','A_NEGATIVE','B_POSITIVE','B_NEGATIVE','AB_POSITIVE','AB_NEGATIVE'];

function LiveDonorProfile() {
  const [profile, setProfile] = useState<BackendDonorProfile | null>(null);
  const [loading, setLoading] = useState(true); const [saving, setSaving] = useState(false); const [error, setError] = useState('');
  const [ready, setReady] = useState(false);
  const [form, setForm] = useState({ bloodGroup: 'O_POSITIVE', dateOfBirth: '', city: '', address: '', availability: 'UNAVAILABLE' as 'AVAILABLE'|'UNAVAILABLE' });
  const refresh = async () => {
    setLoading(true); setError(''); setReady(false);
    try {
      const p = await donorService.profile();
      setProfile(p);
      setForm({bloodGroup:p.bloodGroup,dateOfBirth:p.dateOfBirth,city:p.city,address:p.address??'',availability:p.availability});
      setReady(true);
    } catch (e) {
      if (isMissingProfile(e)) { setProfile(null); setReady(true); }
      else setError(apiErrorMessage(e));
    } finally { setLoading(false); }
  };
  useEffect(() => { void refresh(); }, []);
  const save = async () => { setSaving(true); setError(''); try { const input = { ...form, address:form.address }; const p = profile ? await donorService.updateProfile(input) : await donorService.createProfile(input); setProfile(p); setForm(f=>({...f,availability:p.availability})); } catch(e) { setError(apiErrorMessage(e)); } finally { setSaving(false); } };
  const toggle = async () => { if (!profile) return; setSaving(true); setError(''); try { const p = await donorService.setAvailability(profile.availability === 'AVAILABLE' ? 'UNAVAILABLE' : 'AVAILABLE'); setProfile(p); setForm(f=>({...f,availability:p.availability})); } catch(e) { setError(apiErrorMessage(e)); } finally { setSaving(false); } };
  if (loading) return <div className="card" aria-busy="true">Loading donor profile…</div>;
  return <div className="max-w-xl"><h1 className="flex items-center gap-2 text-3xl font-semibold">Donor profile {profile?.verificationStatus==='APPROVED' && <span className="flex items-center gap-1 rounded-full bg-green-50 px-2 py-0.5 font-sans text-xs text-green-700"><BadgeCheck size={14}/>Approved donor profile</span>}</h1>
    {error && <p role="alert" className="my-3 rounded bg-red-50 p-3 text-sm text-red">{error}</p>}
    {profile && <div className={`card mb-4 ${profile.verificationStatus==='REJECTED'?'border-red-200 bg-red-50':profile.verificationStatus==='APPROVED'?'border-green-200 bg-green-50':'border-amber-300 bg-amber-50'}`}><p className="font-medium">Verification status: {profile.verificationStatus}</p><p className="mt-1 text-sm">{donorVerificationMessage(profile)}</p>{profile.verificationStatus==='REJECTED'&&<p className="mt-1 text-sm">Correct the relevant details below and save to resubmit for review.</p>}</div>}
    {profile && <><div className="card my-4"><p className="font-medium">{profile.name} · {donorGroupLabel(profile.bloodGroup)}</p><p className="text-sm text-navy/60">{profile.email} · {profile.phone}</p><p className="text-sm text-navy/60">Age {profile.age} · {profile.city}</p><p className="mt-2 text-sm">Availability: <b>{profile.availability}</b></p><button className="btn-s mt-3" disabled={saving} onClick={()=>void toggle()}>{profile.availability === 'AVAILABLE' ? 'Mark unavailable' : 'Mark available'}</button><p className="mt-2 text-xs text-navy/60">Next eligible donation date: {profile.nextEligibleDate ?? 'No prior donation recorded'}</p></div>
      <div className="card mb-4"><h2 className="font-medium">Donation history</h2>{profile.donationDates.length ? <ul className="mt-2 space-y-1 text-sm">{profile.donationDates.map(d=><li key={d} className="flex items-center gap-2"><CheckCircle2 size={14}/>{d}</li>)}</ul> : <p className="mt-2 text-sm text-navy/60">No completed donations recorded.</p>}</div></>}
    {!ready && <button className="btn-s" onClick={()=>void refresh()}>Retry</button>}
    {ready && <div className="card grid gap-3"><h2 className="font-medium">{profile ? 'Update donor details' : 'Create donor profile'}</h2>
      {!profile ? <p className="text-sm">Complete these details to submit your donor profile for review.</p> :
        <button className="btn-s justify-self-start" disabled={saving} onClick={()=>void refresh()}>Refresh verification status</button>}
      <label className="text-sm">Blood group<select className="inp mt-1" value={form.bloodGroup} onChange={e=>setForm({...form,bloodGroup:e.target.value})}>{groups.map(g=><option key={g} value={g}>{donorGroupLabel(g)}</option>)}</select></label>
      <label className="text-sm">Date of birth<DatePicker label="Date of birth" value={form.dateOfBirth} onChange={dateOfBirth=>setForm({...form,dateOfBirth})}/></label>
      <label className="text-sm">City<input className="inp mt-1" required value={form.city} onChange={e=>setForm({...form,city:e.target.value})}/></label>
      <label className="text-sm">Address (private)<input className="inp mt-1" value={form.address} onChange={e=>setForm({...form,address:e.target.value})}/></label>
      <button className="btn-p" disabled={saving || !form.dateOfBirth || !form.city.trim()} onClick={()=>void save()}>{saving ? 'Saving…' : profile ? 'Save profile' : 'Create profile'}</button>
    </div>}<p className="mt-3 text-xs text-navy/60">Your contact details and exact address are private. Hospitals see contact details only after you accept their request. Donation eligibility still requires clinical assessment.</p></div>;
}

function DemoDonorProfile() {
  const {notify,donor,setDonorAvail,profile}=useStore(),avail=donor.available,setAvail=setDonorAvail,[f,setF]=useState({Name:profile?.name||'Aarav Sharma','Blood group':profile?.bg||'O-','Date of birth':'1996-04-12',City:profile?.city||'Pune',Phone:'+91 98•••• 4210',Email:'aarav@example.com','Last donation':'2026-10-12'});
  return <div className="max-w-xl"><h1 className="flex flex-wrap items-center gap-2 text-3xl font-semibold">Profile <span className="flex items-center gap-1 rounded-full bg-green-50 px-2 py-0.5 font-sans text-xs text-green-700"><BadgeCheck size={14}/>Verified donor</span></h1><div className="card my-4 flex items-center justify-between"><div><p className="font-medium">Availability</p><p className="text-sm text-navy/60">{avail?'You can receive emergency requests.':'You won’t be matched until you switch back.'}</p></div><button role="switch" aria-checked={avail} aria-label="Availability" disabled={donor.cooling} onClick={async()=>{const n=!avail;await donorService.setAvailability(n?'AVAILABLE':'UNAVAILABLE');setAvail(n);notify(n?'Marked available':'Marked unavailable')}} className={`h-7 w-12 rounded-full p-0.5 transition ${avail?'bg-red':'bg-navy/30'}`}><span className={`block h-6 w-6 rounded-full bg-white transition ${avail?'translate-x-5':''}`}/></button></div><div className="card grid gap-3 sm:grid-cols-2">{Object.entries(f).map(([k,v])=><label key={k} className="text-sm">{k}{k==='Date of birth'||k==='Last donation'?<DatePicker label={k} value={v} onChange={x=>setF({...f,[k]:x})}/>:<input className="inp mt-1" value={v} onChange={e=>setF({...f,[k]:e.target.value})}/>}</label>)}<button className="btn-p sm:col-span-2" onClick={()=>notify('Profile saved')}>Save changes</button></div></div>;
}

export function Profile(){return USE_MOCKS?<DemoDonorProfile/>:<LiveDonorProfile/>;}

export function History(){
  const [profile,setProfile]=useState<BackendDonorProfile|null>(null),[error,setError]=useState(''),[missing,setMissing]=useState(false);
  useEffect(()=>{if(!USE_MOCKS) void donorService.profile().then(setProfile).catch(e=>isMissingProfile(e)?setMissing(true):setError(apiErrorMessage(e)));},[]);
  if(!USE_MOCKS) return <div className="max-w-xl"><h1 className="mb-4 text-3xl font-semibold">Donation history</h1>{error&&<p role="alert" className="card text-red">{error}</p>}{!profile&&!error&&<p className="card">Loading donation history…</p>}{profile?.donationDates.length===0&&<p className="card text-sm text-navy/60">No completed donations recorded.</p>}<ol className="space-y-3">{profile?.donationDates.map(date=><li key={date} className="card flex items-center gap-2"><CheckCircle2 size={16} className="text-green-700"/>Completed donation · {date}</li>)}</ol></div>;
  const {donations,history}=useStore(); const H=[['Oct 12, 2026','City Care Hospital',2],['Aug 03, 2026','LifeCare Blood Bank',1],['May 20, 2026','City Care Hospital',1]] as const;
  return <div className="max-w-xl"><h1 className="mb-4 text-3xl font-semibold">Donation history</h1><div className="mb-6 grid grid-cols-2 gap-3">{[['Total donations',donations],['Total units',donations+3],['Last donation','Oct 12, 2026'],['Lives potentially supported (illustrative)',(donations+3)*3]].map(([l,v])=><div key={l} className="card"><p className="font-serif text-2xl">{v}</p><p className="text-xs text-navy/60">{l}</p></div>)}</div><ol className="space-y-4 border-l-2 border-navy/10 pl-5">{[...history.map(x=>[x.date,x.place,x.units] as const),...H].map(([d,h,u])=><li key={d} className="relative"><span className="absolute -left-[27px] top-1 h-3 w-3 rounded-full bg-red"/><p className="text-sm text-navy/60">{d}</p><p className="font-medium">Blood donation · {h}</p><p className="flex items-center gap-1 text-sm">{u} unit{u>1?'s':''} <CheckCircle2 size={14} className="text-green-700"/> Completed</p></li>)}</ol></div>;
}
