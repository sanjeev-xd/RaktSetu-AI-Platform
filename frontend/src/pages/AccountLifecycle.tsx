import { useCallback, useEffect, useState, type FormEvent } from 'react';
import axios from 'axios';
import { Link, useNavigate } from 'react-router-dom';
import { Modal } from '../components/ui';
import { api, USE_MOCKS } from '../services/api';
import { apiErrorMessage } from '../services/apiErrors';
import { useStore } from '../store';

type RequestView = {
  id: string | null; role: string; state: string | null; revision: number;
  requestedAt: string | null; recoveryDeadline: string | null; reviewReason: string | null; blockers: string[];
};
type Recovery = {state: 'RECOVERY_PERIOD' | 'RETENTION_HOLD' | 'RECOVERED'; recoveryDeadline: string};
const self = '/users/me/account-deletion';
const admin = '/admin/account-deletion-requests';
const labels: Record<string, string> = {
  PENDING_DONOR_CONSENT: 'Resolve pending donor consent requests.',
  ACCEPTED_DONOR_COMMITMENT: 'Resolve accepted donation commitments. Contact support if the parent request has closed.',
  ACTIVE_BLOOD_REQUEST: 'Resolve active hospital blood requests.',
  OUTSTANDING_BANK_ASSIGNMENT: 'Resolve outstanding blood bank assignments and release obligations.',
  USABLE_INVENTORY: 'Reconcile usable inventory through existing inventory workflows.',
};
const showDate = (value: string) => new Date(value).toLocaleString();
function Blockers({items}: {items: string[]}) {
  return items.length ? <ul className="list-disc pl-5">{items.map(item => <li key={item}>{labels[item] ?? item}</li>)}</ul> : null;
}
export function AccountDeletionSettings() {
  const {role, logout} = useStore();
  const navigate = useNavigate();
  const [view, setView] = useState<RequestView>();
  const [error, setError] = useState('');
  const [loading, setLoading] = useState(true);
  const [open, setOpen] = useState(false);
  const [acknowledged, setAcknowledged] = useState(false);
  const [busy, setBusy] = useState(false);
  const close = useCallback(() => { if (!busy) { setOpen(false); setAcknowledged(false); } }, [busy]);
  useEffect(() => {
    if (USE_MOCKS || role === 'admin') return;
    const abort = new AbortController();
    void api.get<RequestView>(self, {signal: abort.signal}).then(({data}) => {
      if (!abort.signal.aborted) setView(data);
    }).catch(failure => { if (!abort.signal.aborted) setError(apiErrorMessage(failure)); })
      .finally(() => { if (!abort.signal.aborted) setLoading(false); });
    return () => abort.abort();
  }, [role]);
  if (USE_MOCKS || role === 'admin') return <section className="card"><h2 className="font-semibold">Account settings</h2><p>Account deletion is currently unavailable.</p></section>;

  async function change(event?: FormEvent<HTMLFormElement>) {
    event?.preventDefault();
    if (!view || busy) return;
    const form = event?.currentTarget;
    const password = form ? String(new FormData(form).get('password') ?? '') : '';
    form?.reset();
    setBusy(true);
    setError('');
    try {
      const {data} = event
        ? await api.post<RequestView>(self, {password, acknowledged})
        : await api.post<RequestView>(self + '/cancel', {expectedRevision: view.revision});
      setView(data);
      setOpen(false);
      setAcknowledged(false);
      if (data.state === 'RECOVERY_PERIOD') {
        logout();
        navigate('/recover-account', {replace: true});
      }
    } catch (failure) {
      setError(apiErrorMessage(failure));
      if (axios.isAxiosError(failure) && failure.response?.status === 409) {
        try { setView((await api.get<RequestView>(self)).data); } catch { /* retain the original error */ }
      }
    } finally { setBusy(false); }
  }

  return <section className="card space-y-3">
    <h2 className="text-xl font-semibold">Account deletion request</h2>
    <p>Deactivation stops account access. Historical records are retained. You can recover your account within 30 days of deactivation.</p>
    {role !== 'donor' && <p>Your account stays active while an administrator reviews the request.</p>}
    {loading && <p role="status">Checking eligibility…</p>}
    {error && !open && <p role="alert">{error}</p>}
    {view && <>
      <Blockers items={view.blockers}/>
      {view.reviewReason && <p>Rejection reason: {view.reviewReason}</p>}
      {view.state === 'PENDING_REVIEW'
        ? <><p role="status">Pending administrator review.</p><button className="btn-s" disabled={busy} onClick={() => void change()}>Cancel request</button></>
        : <button className="btn-p" disabled={busy || view.blockers.length > 0} onClick={() => setOpen(true)}>Request account deactivation</button>}
    </>}
    <Modal title="Confirm account deactivation request" open={open} onClose={close}>
      <form className="space-y-3" onSubmit={change}>
        <label className="block">Current password<input className="inp mt-1" name="password" type="password" autoComplete="current-password" required maxLength={72}/></label>
        <label className="flex items-start gap-2"><input type="checkbox" required checked={acknowledged} onChange={e => setAcknowledged(e.target.checked)}/> I understand access stops after deactivation and historical records are retained.</label>
        {error && <p role="alert">{error}</p>}
        <button className="btn-p" disabled={busy || !acknowledged}>{busy ? 'Submitting…' : 'Confirm request'}</button>
      </form>
    </Modal>
  </section>;
}

export function AccountRecovery() {
  const [status, setStatus] = useState<Recovery>();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  async function recover(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (busy) return;
    const form = event.currentTarget;
    const fields = new FormData(form);
    const body = {email: String(fields.get('email') ?? ''), password: String(fields.get('password') ?? '')};
    (form.elements.namedItem('password') as HTMLInputElement).value = '';
    setBusy(true);
    setError('');
    try {
      const result = await api.post<Recovery>('/auth/account-recovery/' + (status?.state === 'RECOVERY_PERIOD' ? 'complete' : 'status'), body);
      setStatus(result.data);
    } catch (failure) { setError(apiErrorMessage(failure)); }
    finally { setBusy(false); }
  }
  return <main className="mx-auto max-w-lg p-6"><section className="card space-y-4">
    <h1 className="text-2xl font-semibold">Recover account</h1>
    {status?.state === 'RECOVERY_PERIOD' && <p role="status">Recovery is available until {showDate(status.recoveryDeadline)}. After recovery, sign in again.</p>}
    {status?.state === 'RETENTION_HOLD' && <p role="status">The recovery period has ended.</p>}
    {status?.state === 'RECOVERED' && <p role="status">Account recovered. Sign in to continue.</p>}
    {(!status || status.state === 'RECOVERY_PERIOD') && <form className="space-y-3" onSubmit={recover}>
      <label className="block">Email<input className="inp" name="email" type="email" autoComplete="username" required maxLength={254}/></label>
      <label className="block">Current password<input className="inp" name="password" type="password" autoComplete="current-password" required maxLength={72}/></label>
      <button className="btn-p" disabled={busy}>{busy ? 'Checking…' : status ? 'Confirm recovery' : 'Check recovery availability'}</button>
    </form>}
    {error && <p role="alert">{error}</p>}
    <Link className="text-red" to="/login">Back to login</Link>
  </section></main>;
}

export function AdminAccountDeletion() {
  const [items, setItems] = useState<RequestView[]>([]);
  const [role, setRole] = useState('');
  const [state, setState] = useState('PENDING_REVIEW');
  const [page, setPage] = useState(0);
  const [from, setFrom] = useState('');
  const [before, setBefore] = useState('');
  const [pages, setPages] = useState(0);
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);
  const [loading, setLoading] = useState(true);
  const [reload, setReload] = useState(0);
  const [decision, setDecision] = useState<{item: RequestView; action: 'approve' | 'reject'}>();
  const close = useCallback(() => { if (!busy) setDecision(undefined); }, [busy]);
  useEffect(() => {
    const abort = new AbortController();
    setLoading(true);
    void api.get<{content: RequestView[]; totalPages: number}>(admin, {params: {role: role || undefined, state, page, size: 20,
      from: from ? new Date(from).toISOString() : undefined,
      to: before ? new Date(before).toISOString() : undefined}, signal: abort.signal})
      .then(({data}) => { if (!abort.signal.aborted) { setItems(data.content); setPages(data.totalPages); } })
      .catch(failure => { if (!abort.signal.aborted) setError(apiErrorMessage(failure)); })
      .finally(() => { if (!abort.signal.aborted) setLoading(false); });
    return () => abort.abort();
  }, [role, state, from, before, page, reload]);
  async function decide(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (!decision || busy) return;
    setBusy(true);
    setError('');
    try {
      const {item, action} = decision;
      await api.post(admin + '/' + item.id + '/' + action, {
        expectedRevision: item.revision, reason: String(new FormData(event.currentTarget).get('reason') ?? '').trim(),
      });
      setDecision(undefined);
      setReload(n => n + 1);
    } catch (failure) {
      setError(apiErrorMessage(failure));
      if (axios.isAxiosError(failure) && failure.response?.status === 409) {
        setDecision(undefined);
        setReload(n => n + 1);
      }
    } finally { setBusy(false); }
  }
  return <section className="space-y-4">
    <h1 className="text-2xl font-semibold">Account deletion requests</h1>
    <div className="flex flex-wrap gap-3">
      <label>Role <select className="inp" value={role} onChange={e => { setRole(e.target.value); setPage(0); }}><option value="">All roles</option><option>HOSPITAL</option><option>BLOOD_BANK</option><option>DONOR</option></select></label>
      <label>Status <select className="inp" value={state} onChange={e => { setState(e.target.value); setPage(0); }}>{['PENDING_REVIEW','RECOVERY_PERIOD','REJECTED','CANCELLED','RECOVERED','RETENTION_HOLD'].map(s => <option key={s}>{s}</option>)}</select></label>
    </div>
      <div className="flex flex-wrap gap-3">
        <label>Requested on or after (UTC)<input className="inp" type="date" value={from} onChange={e => { setFrom(e.target.value); setPage(0); }}/></label>
        <label>Requested before (UTC)<input className="inp" type="date" value={before} onChange={e => { setBefore(e.target.value); setPage(0); }}/></label>
      </div>
    {error && !decision && <p role="alert">{error}</p>}
    {loading ? <p role="status">Loading requests…</p> : items.length === 0 ? <p>No requests found.</p> : items.map(item =>
      <article className="card space-y-2" key={item.id}><p>{item.role} · {item.state}</p>
        <p className="break-all text-sm">{item.requestedAt && showDate(item.requestedAt)} · {item.id}</p>
        <Blockers items={item.blockers}/>
        {item.state === 'PENDING_REVIEW' && <div className="flex gap-2">
          <button className="btn-p" disabled={item.blockers.length > 0} onClick={() => setDecision({item, action: 'approve'})}>Approve</button>
          <button className="btn-s" onClick={() => setDecision({item, action: 'reject'})}>Reject</button>
        </div>}
      </article>)}
    <div className="flex gap-2"><button className="btn-s" disabled={loading || page === 0} onClick={() => setPage(page - 1)}>Previous</button><button className="btn-s" disabled={loading || page + 1 >= pages} onClick={() => setPage(page + 1)}>Next</button></div>
    <Modal open={!!decision} onClose={close} title={decision?.action === 'approve' ? 'Approve deactivation' : 'Reject request'}>
      <form className="space-y-3" onSubmit={decide}>
        {decision?.action === 'reject' && <label className="block">Rejection reason<textarea className="inp" name="reason" maxLength={500} required/></label>}
        {error && <p role="alert">{error}</p>}
        <button className="btn-p" disabled={busy}>{busy ? 'Saving…' : 'Confirm decision'}</button>
      </form>
    </Modal>
  </section>;
}
