import axios from 'axios';
import { useCallback, useEffect, useRef, useState, type FormEvent } from 'react';
import { Link } from 'react-router-dom';
import { api, publicApi } from '../services/api';
import { apiErrorMessage } from '../services/apiErrors';

const publicPath = '/public/blood-assistance';
const hospitalPath = '/hospitals/me/blood-assistance';
export const publicAssistanceClient = import.meta.env?.MODE === 'pilot' ? api : publicApi;
const groups = ['O_NEGATIVE','O_POSITIVE','A_NEGATIVE','A_POSITIVE','B_NEGATIVE','B_POSITIVE','AB_NEGATIVE','AB_POSITIVE'];
const components = ['RBC','PLASMA','PLATELETS'];
const urgencies = ['ROUTINE','URGENT','EMERGENCY'];
const states = ['PENDING_VERIFICATION','APPROVED','REJECTED'];
const label = (value: string) => value.toLowerCase().replace(/_/g,' ').replace(/^./, first => first.toUpperCase());
const groupLabel = (value: string) => value.replace('_POSITIVE','+').replace('_NEGATIVE','-');
type Hospital = {id: string; name: string; city: string};
type Clinical = {bloodGroup: string; component: string; units: number; urgency: string};
type Summary = Omit<Clinical,'urgency'> & {id: string; city: string; reportedUrgency: string; state: string;
  revision: number; submittedAt: string; decidedAt: string | null};
type Detail = {request: Summary; representativeName: string; callbackNumber: string; rejectionReason: string | null};
type Queue = {content: Summary[]; totalElements: number; page: number; size: number};

function submissionKey() {
  const bytes = crypto.getRandomValues(new Uint8Array(32));
  return btoa(String.fromCharCode(...bytes)).replace(/[+]/g,'-').replace(/\//g,'_').replace(/=+$/,'');
}

function publicError(error: unknown, tracking = false) {
  const status = axios.isAxiosError(error) ? error.response?.status : undefined;
  if (status === 429) return 'Too many attempts. Please try again later.';
  if (tracking && status === 404) return 'This tracking credential is invalid or has expired.';
  if (status === 403) return 'The selected hospital is unavailable for assistance.';
  if (status === 409) return 'This submission changed. Review the form and submit again.';
  if (status === 400 || status === 413) return 'Review the fields and try again.';
  if (!tracking && axios.isAxiosError(error) && error.config?.method === 'post')
    return 'Submission not confirmed. Keep this page open and retry without changing the form to reuse the same request key.';
  return 'Blood assistance is unavailable right now. Please try again later.';
}

function ClinicalFields({value, onChange, reported = false}: {
  value: Clinical; onChange: (value: Clinical) => void; reported?: boolean;
}) {
  return <div className="grid gap-3 sm:grid-cols-2">
    <label>Blood group<select className="inp mt-1" value={value.bloodGroup} onChange={e => onChange({...value,bloodGroup:e.target.value})}>
      {groups.map(item => <option key={item} value={item}>{groupLabel(item)}</option>)}</select></label>
    <label>Component<select className="inp mt-1" value={value.component} onChange={e => onChange({...value,component:e.target.value})}>
      {components.map(item => <option key={item} value={item}>{item}</option>)}</select></label>
    <label>Units<input className="inp mt-1" type="number" min={1} max={20} required value={Number.isNaN(value.units) ? '' : value.units}
      onChange={e => onChange({...value,units:e.target.valueAsNumber})}/></label>
    <label>{reported ? 'Reported urgency' : 'Confirmed urgency'}<select aria-label={reported ? 'Reported urgency' : 'Confirmed urgency'} className="inp mt-1" value={value.urgency}
      onChange={e => onChange({...value,urgency:e.target.value})}>
      {urgencies.map(item => <option key={item} value={item}>{label(item)}</option>)}</select></label>
  </div>;
}

export function RequestBloodAssistance() {
  const [hospitals,setHospitals] = useState<Hospital[]>([]);
  const [searchDraft,setSearchDraft] = useState('');
  const [search,setSearch] = useState('');
  const [page,setPage] = useState(0);
  const [hospital,setHospital] = useState('');
  const [clinical,setClinical] = useState<Clinical>({bloodGroup:'O_POSITIVE',component:'RBC',units:1,urgency:'ROUTINE'});
  const [directoryLoading,setDirectoryLoading] = useState(true);
  const [directoryError,setDirectoryError] = useState('');
  const [error,setError] = useState('');
  const [busy,setBusy] = useState(false);
  const [confirmation,setConfirmation] = useState<{trackingCredential:string; trackingExpiresAt:string}>();
  const [copyMessage,setCopyMessage] = useState('');
  const attempt = useRef<{signature:string;key:string}>(undefined);
  const processing = useRef(false);

  useEffect(() => {
    const abort = new AbortController();
    setDirectoryLoading(true); setDirectoryError(''); setHospital('');
    void publicAssistanceClient.get<Hospital[]>(publicPath+'/hospitals',{params:{search,page,size:20},signal:abort.signal})
      .then(({data}) => {if(!abort.signal.aborted) setHospitals(data);})
      .catch(failure => {if(!abort.signal.aborted){setHospitals([]);setDirectoryError(publicError(failure));}})
      .finally(() => {if(!abort.signal.aborted)setDirectoryLoading(false);});
    return () => abort.abort();
  }, [search,page]);

  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!hospital || processing.current) return;
    const fields = new FormData(event.currentTarget);
    const {urgency, ...blood} = clinical;
    const body = {...blood, hospitalId:hospital, reportedUrgency:urgency,
      representativeName:String(fields.get('representativeName') ?? '').trim(),
      callbackNumber:String(fields.get('callbackNumber') ?? '').trim()};
    const signature = JSON.stringify(body);
    processing.current = true; setBusy(true); setError('');
    try {
      if (attempt.current?.signature !== signature) attempt.current = {signature,key:submissionKey()};
      const {data} = await publicAssistanceClient.post(publicPath+'/requests',body,{headers:{'Idempotency-Key':attempt.current.key}});
      attempt.current = undefined;
      setConfirmation(data);
    } catch (failure) {
      setError(publicError(failure));
    } finally {processing.current = false; setBusy(false);}
  }

  return <main className="mx-auto max-w-2xl space-y-4 p-5">
    <nav className="flex flex-wrap gap-4 text-sm"><Link to="/">Home</Link><Link to="/find-blood">Find blood</Link>
      <Link to="/blood-assistance/track">Track a request</Link></nav>
    <h1 className="text-3xl font-semibold">Request blood assistance</h1>
    {confirmation ? <section className="card space-y-3" aria-live="polite">
      <h2 className="text-xl font-semibold">Submitted for hospital verification</h2>
      <p>Save this private tracking credential. Anyone with it can view the request status.</p>
      <label>Tracking credential<input className="inp mt-1 font-mono" value={confirmation.trackingCredential} readOnly
        autoComplete="off" spellCheck={false}/></label>
      <button className="btn-s" onClick={async () => {
        try {await navigator.clipboard.writeText(confirmation.trackingCredential);setCopyMessage('Credential copied.');}
        catch {setCopyMessage('Select the credential to copy it manually.');}
      }}>Copy credential</button>
      {copyMessage && <p role="status">{copyMessage}</p>}
      <p>Tracking is available until {new Date(confirmation.trackingExpiresAt).toLocaleString()}.</p>
      <Link to="/blood-assistance/track" className="text-red">Open tracking</Link>
    </section> : <>
      <p>A participating hospital reviews your submission. Submission does not guarantee blood availability or fulfilment.</p>
      <form className="card flex flex-wrap items-end gap-2" onSubmit={e => {e.preventDefault();setPage(0);setSearch(searchDraft.trim());}}>
        <label className="min-w-48 flex-1">Find a participating hospital
          <input className="inp mt-1" value={searchDraft} maxLength={100} onChange={e => setSearchDraft(e.target.value)}/></label>
        <button className="btn-s" disabled={busy}>Search</button>
      </form>
      <form className="card space-y-4" onSubmit={submit}>
        {import.meta.env?.MODE === 'pilot' && <p className="text-sm text-navy/80">
          Leave out patient details. For emergencies, contact local emergency services directly.
        </p>}
        {directoryLoading && <p role="status">Loading hospitals…</p>}
        {directoryError && <p role="alert">{directoryError}</p>}
        {!directoryLoading && !directoryError && !hospitals.length && <p>No participating hospitals found.</p>}
        <label>Hospital<select className="inp mt-1" required value={hospital} onChange={e => setHospital(e.target.value)}
          disabled={directoryLoading || busy}>
          <option value="">Select a hospital</option>
          {hospitals.map(item => <option key={item.id} value={item.id}>{item.name} — {item.city}</option>)}
        </select></label>
        <div className="flex gap-2">
          <button type="button" className="btn-s" disabled={!page || directoryLoading || busy} onClick={() => setPage(page-1)}>Previous hospitals</button>
          <button type="button" className="btn-s" disabled={hospitals.length<20 || directoryLoading || busy} onClick={() => setPage(page+1)}>Next hospitals</button>
        </div>
        <label className="block">Representative name<input className="inp mt-1" name="representativeName" required maxLength={100}/></label>
        <label className="block">Callback number<input className="inp mt-1" name="callbackNumber" type="tel" autoComplete="tel"
          pattern="[+]?[0-9]{7,15}" required maxLength={16}/></label>
        <ClinicalFields value={clinical} onChange={setClinical} reported/>
        <p className="text-sm text-navy/70">Only the reviewing hospital can see your contact details. The hospital confirms urgency.</p>
        {error && <p role="alert" className="text-red">{error}</p>}
        <button className="btn-p" disabled={!hospital || busy || directoryLoading}>{busy?'Submitting…':'Submit for verification'}</button>
      </form>
    </>}
  </main>;
}

export function TrackBloodAssistance() {
  const [result,setResult] = useState<string>();
  const [error,setError] = useState('');
  const [busy,setBusy] = useState(false);
  const messages: Record<string,string> = {
    PENDING_VERIFICATION:'Awaiting hospital verification.',
    APPROVED:'The hospital approved the assistance request. Approval does not guarantee fulfilment.',
    REJECTED:'The hospital did not approve the assistance request.',
  };
  async function track(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (busy) return;
    const form = event.currentTarget;
    const credential = String(new FormData(form).get('credential') ?? '').trim();
    form.reset(); setBusy(true); setError(''); setResult(undefined);
    try {
      const {data} = await publicAssistanceClient.post<{state:string}>(publicPath+'/tracking',{credential});
      setResult(messages[data.state] ?? 'Status unavailable.');
    } catch (failure) {setError(publicError(failure,true));}
    finally {setBusy(false);}
  }
  return <main className="mx-auto max-w-xl space-y-4 p-5">
    <Link to="/blood-assistance" className="text-red">Request blood assistance</Link>
    <h1 className="text-3xl font-semibold">Track blood assistance</h1>
    <form className="card space-y-3" onSubmit={track}>
      <label className="block">Tracking credential<input className="inp mt-1" name="credential" type="password"
        maxLength={43} required autoComplete="off"/></label>
      <button className="btn-p" disabled={busy}>{busy?'Checking…':'Check status'}</button>
    </form>
    {result && <p role="status">{result}</p>}
    {error && <p role="alert" className="text-red">{error}</p>}
  </main>;
}

export function HospitalBloodAssistance() {
  const [participating,setParticipating] = useState<boolean>();
  const [status,setStatus] = useState('PENDING_VERIFICATION');
  const [urgency,setUrgency] = useState('');
  const [reference,setReference] = useState('');
  const [from,setFrom] = useState('');
  const [until,setUntil] = useState('');
  const [page,setPage] = useState(0);
  const [queue,setQueue] = useState<Queue>();
  const [detail,setDetail] = useState<Detail>();
  const [clinical,setClinical] = useState<Clinical>();
  const [mode,setMode] = useState<'approve'|'reject'>();
  const [reason,setReason] = useState('');
  const [loading,setLoading] = useState(true);
  const [saving,setSaving] = useState(false);
  const [error,setError] = useState('');
  const [notice,setNotice] = useState('');
  const [revision,setRevision] = useState(0);

  useEffect(() => {
    const abort = new AbortController();
    void api.get<{participating:boolean}>(hospitalPath+'/participation',{signal:abort.signal})
      .then(({data}) => {if(!abort.signal.aborted)setParticipating(data.participating);})
      .catch(failure => {if(!abort.signal.aborted)setError(apiErrorMessage(failure));});
    return () => abort.abort();
  }, []);

  useEffect(() => {
    const abort = new AbortController();
    setLoading(true);
    void api.get<Queue>(hospitalPath,{signal:abort.signal,params:{
      state:status || undefined, urgency:urgency || undefined, reference:reference || undefined, page,size:20,
      from:from ? new Date(from).toISOString() : undefined,
      until:until ? new Date(until).toISOString() : undefined,
    }}).then(({data})=>{if(!abort.signal.aborted)setQueue(data);})
      .catch(failure=>{if(!abort.signal.aborted){setQueue(undefined);setError(apiErrorMessage(failure));}})
      .finally(()=>{if(!abort.signal.aborted)setLoading(false);});
    return () => abort.abort();
  }, [status,urgency,reference,from,until,page,revision]);

  const close = useCallback(() => {setDetail(undefined);setMode(undefined);setReason('');}, []);
  async function detailFor(id:string) {
    setSaving(true);setError('');close();
    try {
      const {data} = await api.get<Detail>(hospitalPath+'/'+id);
      setDetail(data);
      setClinical({bloodGroup:data.request.bloodGroup,component:data.request.component,units:data.request.units,urgency:'ROUTINE'});
    } catch (failure) {setError(apiErrorMessage(failure));}
    finally {setSaving(false);}
  }
  async function setEnrollment() {
    if (participating === undefined || saving) return;
    setSaving(true);setError('');
    try {
      const {data} = await api.put<{participating:boolean}>(hospitalPath+'/participation',{participating:!participating});
      setParticipating(data.participating);
    } catch (failure) {setError(apiErrorMessage(failure));}
    finally {setSaving(false);}
  }
  async function decide(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!detail || !mode || !clinical || saving) return;
    setSaving(true);setError('');setNotice('');
    try {
      const result = await api.post(hospitalPath+'/'+detail.request.id+'/'+mode,
        mode==='approve' ? {...clinical,expectedRevision:detail.request.revision}
                         : {reason:reason.trim(),expectedRevision:detail.request.revision});
      setNotice(mode==='approve'?'Official request created: '+result.data.id:'Assistance request rejected.');
      close();setRevision(value=>value+1);
    } catch (failure) {
      if (axios.isAxiosError(failure) && failure.response?.status === 409) {
        close();setRevision(value=>value+1);setNotice('The request changed. Review the refreshed queue before trying again.');
      } else setError(apiErrorMessage(failure));
    } finally {setSaving(false);}
  }

  return <div className="space-y-4">
    <h1 className="text-3xl font-semibold">Public blood assistance</h1>
    <section className="card space-y-2"><h2 className="font-semibold">Hospital participation</h2>
      <p>{participating===undefined?'Checking participation…':participating?'Accepting public assistance submissions.':'Public submissions are disabled for this hospital.'}</p>
      <button className="btn-s" disabled={saving || participating===undefined} onClick={() => void setEnrollment()}>
        {participating?'Stop accepting submissions':'Accept public submissions'}</button>
    </section>
    <div className="card grid gap-3 sm:grid-cols-2 lg:grid-cols-3">
      <label>Status<select aria-label="Status" className="inp" value={status} onChange={e=>{setStatus(e.target.value);setPage(0);}}>
        <option value="">All statuses</option>{states.map(item=><option key={item} value={item}>{label(item)}</option>)}</select></label>
      <label>Reported urgency<select aria-label="Reported urgency" className="inp" value={urgency} onChange={e=>{setUrgency(e.target.value);setPage(0);}}>
        <option value="">All urgencies</option>{urgencies.map(item=><option key={item} value={item}>{label(item)}</option>)}</select></label>
      <label>Request reference<input className="inp" value={reference} maxLength={36} onChange={e=>{setReference(e.target.value);setPage(0);}}/></label>
      <label>Submitted on or after (UTC)<input type="date" className="inp" value={from} onChange={e=>{setFrom(e.target.value);setPage(0);}}/></label>
      <label>Submitted before (UTC)<input type="date" className="inp" value={until} onChange={e=>{setUntil(e.target.value);setPage(0);}}/></label>
      <button className="btn-s self-end" onClick={()=>{setError('');setRevision(value=>value+1);}}>Refresh</button>
    </div>
    {loading && <p role="status">Loading assistance requests…</p>}
    {notice && <p role="status">{notice}</p>}
    {error && <p role="alert" className="text-red">{error}</p>}
    {!loading && queue && !queue.content.length && <p>No assistance requests found.</p>}
    {!loading && queue?.content.map(item => <article key={item.id} className="card space-y-2">
      <p className="font-semibold">{groupLabel(item.bloodGroup)} · {item.component} · {item.units} {item.units === 1 ? 'unit' : 'units'}</p>
      <p>{label(item.state)} · {label(item.reportedUrgency)} reported</p>
      <p className="break-all text-sm">{item.id} · {new Date(item.submittedAt).toLocaleString()}</p>
      <button className="btn-s" disabled={saving} onClick={()=>void detailFor(item.id)}>Review details</button>
    </article>)}
    <div className="flex gap-2">
      <button className="btn-s" disabled={!page || loading} onClick={()=>setPage(page-1)}>Previous</button>
      <button className="btn-s" disabled={loading || !queue || (page+1)*20>=queue.totalElements} onClick={()=>setPage(page+1)}>Next</button>
    </div>
    {detail && <section className="card space-y-3" aria-labelledby="assistance-detail">
      <h2 id="assistance-detail" className="text-xl font-semibold">Assistance request details</h2>
      <p>{detail.representativeName} · {detail.callbackNumber}</p>
      {detail.rejectionReason && <p>Rejection reason: {detail.rejectionReason}</p>}
      <button className="btn-s" disabled={saving} onClick={close}>Close details</button>
      {detail.request.state==='PENDING_VERIFICATION' && <div className="flex flex-wrap gap-2">
        <button className="btn-p" disabled={!participating || saving} onClick={()=>setMode('approve')}>Approve</button>
        <button className="btn-s" disabled={saving} onClick={()=>setMode('reject')}>Reject</button>
      </div>}
      {mode && clinical && <form className="space-y-3" onSubmit={decide}>
        {mode==='approve' ? <>
          <p>Confirm clinical details. The confirmed urgency controls the official request and its notifications.</p>
          <ClinicalFields value={clinical} onChange={setClinical}/>
          <label className="flex items-center gap-2"><input type="checkbox" required/> Confirm official request creation</label>
        </> : <label className="block">Rejection reason<textarea className="inp" required maxLength={300} value={reason}
          onChange={e=>setReason(e.target.value)}/></label>}
        <button className="btn-p" disabled={saving}>{saving?'Saving…':mode==='approve'?'Confirm approval':'Confirm rejection'}</button>
      </form>}
    </section>}
  </div>;
}
