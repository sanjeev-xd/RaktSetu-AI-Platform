import { createPortal } from 'react-dom';
import { DonationCertificate } from './DonationCertificate';
import { useEffect, useState } from 'react';
import { api } from '../services/api';
import { apiErrorMessage } from '../services/apiErrors';
import { EmptyState } from '../components/ui';

type Kind = 'CERTIFICATE' | 'POINTS' | 'BADGE' | 'BENEFIT';
type Policy = { certificates: boolean; points: number; milestone: number; assistance: boolean; reminderDays: number };
type Summary = { recognitionPoints: number; completedDonations: number; nextEligibleDate: string | null; policy: Policy; assistanceTerms: string };
type Reward = { id: string; donorProfileId: string | null; kind: Kind; rewardKey: string; points: number; donationReference: string;
  donationDate: string; issuanceDate: string; expiresAt: string | null; status: 'ACTIVE' | 'EXPIRED' | null;
  donorName: string | null; issuer: string | null };
type RewardPage = { content: Reward[]; totalElements: number; page: number; size: number };
type Statistics = { policy: Policy; totals: { certificates: number; recognitionPoints: number; badges: number; activeBenefits: number; expiredBenefits: number } };

const categories: Record<Kind, string> = {
  CERTIFICATE: 'Donation certificates', POINTS: 'Recognition points', BADGE: 'Milestone badges', BENEFIT: 'Conditional assistance',
};
const pageSize = 20;

function useRewardData<T>(url: string) {
  const [value, setValue] = useState<T>();
  const [error, setError] = useState('');
  const [loading, setLoading] = useState(true);
  useEffect(() => {
    const request = new AbortController();
    setLoading(true);
    setValue(undefined);
    setError('');
    api.get<T>(url, { signal: request.signal }).then(response => {
      if (!request.signal.aborted) setValue(response.data);
    }).catch(error => {
      if (!request.signal.aborted) setError(apiErrorMessage(error));
    }).finally(() => {
      if (!request.signal.aborted) setLoading(false);
    });
    return () => request.abort();
  }, [url]);
  return { value, error, loading };
}

function eventsUrl(path: string, kind: Kind | '', page: number, filters: Record<string, string> = {}) {
  const params = new URLSearchParams({page: String(page), size: String(pageSize)});
  if (kind) params.set('kind', kind);
  for (const [key, value] of Object.entries(filters)) if (value) params.set(key, value);
  return path + '?' + params.toString();
}

function eventDescription(event: Reward) {
  if (event.kind === 'POINTS') return event.points + ' recognition points for a completed donation';
  if (event.kind === 'BADGE') return 'Donation milestone reached · ' + event.rewardKey.replace('donations-', '') + ' completed donations';
  if (event.kind === 'BENEFIT') return 'Conditional assistance · ' + (event.status === 'ACTIVE' ? 'Active' : 'Expired');
  return 'Voluntary blood donation certificate';
}

function day(value: string) {
  return new Intl.DateTimeFormat('en-GB', {day: 'numeric', month: 'long', year: 'numeric', timeZone: 'UTC'}).format(new Date(value));
}

function PolicyStatus({policy}: {policy: Policy}) {
  return <ul className="space-y-1 text-sm">
    <li>Certificate issuance {policy.certificates ? 'enabled' : 'unavailable'}</li>
    <li>Recognition points {policy.points > 0 ? 'enabled' : 'unavailable pending policy approval'}</li>
    <li>Milestone awards {policy.milestone > 0 ? 'enabled' : 'unavailable pending policy approval'}</li>
    <li>Conditional assistance issuance {policy.assistance ? 'enabled' : 'unavailable pending policy approval'}</li>
  </ul>;
}

export function DonorRewards() {
  const summary = useRewardData<Summary>('/donors/me/rewards');
  const [kind, setKind] = useState<Kind | ''>('');
  const [page, setPage] = useState(0);
  const [selected, setSelected] = useState<Reward>();
  const [downloadError, setDownloadError] = useState('');
  const [downloading, setDownloading] = useState(false);
  const events = useRewardData<RewardPage>(eventsUrl('/donors/me/rewards/events', kind, page));

  async function download(certificate: Reward) {
    setDownloadError('');
    setDownloading(true);
    try {
      const response = await api.get<Blob>('/donors/me/rewards/certificates/' + encodeURIComponent(certificate.id) + '/pdf', {responseType: 'blob'});
      const url = URL.createObjectURL(response.data);
      const link = document.createElement('a');
      link.href = url;
      link.download = 'raktsetu-certificate-' + certificate.id + '.pdf';
      link.click();
      window.setTimeout(() => URL.revokeObjectURL(url), 30000);
    } catch (error) {
      setDownloadError(apiErrorMessage(error));
    } finally {
      setDownloading(false);
    }
  }

  return <div className="max-w-4xl space-y-4">
    <h1 className="text-3xl font-semibold">Rewards &amp; Benefits</h1>
    <p className="text-sm text-navy/70">Donation is voluntary. Recognition points have no monetary value and cannot be transferred.</p>
    {summary.loading && <p role="status">Loading rewards overview…</p>}
    {summary.error && <p role="alert" className="text-red">{summary.error}</p>}
    {summary.value && <>
      <div className="grid gap-3 sm:grid-cols-3">
        <div className="card"><strong>{summary.value.recognitionPoints}</strong><p>Recognition points</p></div>
        <div className="card"><strong>{summary.value.completedDonations}</strong><p>Recorded completed donations</p></div>
        <div className="card"><strong>{summary.value.nextEligibleDate ? day(summary.value.nextEligibleDate) : 'No date recorded'}</strong><p>Next eligible donation date</p></div>
      </div>
      {summary.value.policy.milestone > 0 && <div className="card">
        <h2 className="font-semibold">Donation milestone</h2>
        <p>{Math.min(summary.value.completedDonations, summary.value.policy.milestone)} of {summary.value.policy.milestone} recorded donations</p>
        <progress aria-label="Donation milestone progress" max={summary.value.policy.milestone} value={summary.value.completedDonations} />
      </div>}
      <div className="card space-y-2"><h2 className="font-semibold">Availability and terms</h2>
        <PolicyStatus policy={summary.value.policy} />
        <p className="text-sm text-navy/70">{summary.value.assistanceTerms}</p>
        <p className="text-sm text-navy/70">Completing the cooldown does not establish medical fitness.</p>
      </div>
    </>}
    <h2 className="text-xl font-semibold">Reward history</h2>
    <label className="block max-w-xs text-sm">Reward category
      <select className="inp mt-1" value={kind} onChange={event => {
        setKind(event.target.value as Kind | ''); setPage(0); setSelected(undefined);
      }}>
        <option value="">All rewards</option>
        {Object.entries(categories).map(([value, label]) => <option key={value} value={value}>{label}</option>)}
      </select>
    </label>
    <EventList data={events} page={page} setPage={setPage} onCertificate={setSelected} />
    {selected && <section className="space-y-3" aria-label="Certificate preview">
      <DonationCertificate name={selected.donorName} hospital={selected.issuer} id={selected.id}
        donationDate={day(selected.donationDate)} issuanceDate={day(selected.issuanceDate)} />
      {createPortal(<div className="certificate-print" aria-hidden="true">
        <DonationCertificate name={selected.donorName} hospital={selected.issuer} id={selected.id}
          donationDate={day(selected.donationDate)} issuanceDate={day(selected.issuanceDate)} />
      </div>, document.body)}
      <div className="flex flex-wrap gap-2">
        <button className="btn-p" disabled={downloading} onClick={() => void download(selected)}>{downloading ? 'Downloading…' : 'Download PDF'}</button>
        <button className="btn-s" onClick={() => window.print()}>Print</button>
        <button className="btn-s" onClick={() => { setSelected(undefined); setDownloadError(''); }}>Close preview</button>
      </div>
      {downloadError && <p role="alert" className="text-red">{downloadError}</p>}
    </section>}
  </div>;
}

function EventList({data, page, setPage, onCertificate}: {
  data: ReturnType<typeof useRewardData<RewardPage>>; page: number; setPage: (page: number) => void;
  onCertificate?: (event: Reward) => void;
}) {
  if (data.loading) return <p role="status">Loading reward records…</p>;
  if (data.error) return <p role="alert" className="text-red">{data.error}</p>;
  if (!data.value?.content.length) return <EmptyState title="No reward records" body="There are no records for this selection." />;
  const count = Math.ceil(data.value.totalElements / pageSize);
  return <>
    <ul className="grid gap-3 sm:grid-cols-2">
      {data.value.content.map(event => <li key={event.id} className="card min-w-0">
        <p className="font-semibold">{eventDescription(event)}</p>
        <p className="break-all text-sm">{event.donationReference} · {day(event.issuanceDate)}</p>
        {event.donorProfileId && <p className="break-all text-sm">Donor profile {event.donorProfileId}</p>}
        {event.expiresAt && <p className="text-sm">Valid until {day(event.expiresAt)}{event.status === 'ACTIVE'
          ? ' · ' + Math.max(0, Math.ceil((Date.parse(event.expiresAt) - Date.now()) / 86400000)) + ' days remaining' : ''}</p>}
        {onCertificate && event.kind === 'CERTIFICATE' && <button className="btn-s mt-2" onClick={() => onCertificate(event)}>View certificate</button>}
      </li>)}
    </ul>
    <div className="flex items-center gap-2">
      <button className="btn-s" disabled={page === 0} onClick={() => setPage(page - 1)}>Previous</button>
      <span className="text-sm">Page {page + 1} of {count}</span>
      <button className="btn-s" disabled={page + 1 >= count} onClick={() => setPage(page + 1)}>Next</button>
    </div>
  </>;
}

export function AdminRewards() {
  const stats = useRewardData<Statistics>('/admin/rewards/statistics');
  const [draft, setDraft] = useState({donor: '', from: '', through: ''});
  const [filters, setFilters] = useState(draft);
  const [kind, setKind] = useState<Kind | ''>('');
  const [page, setPage] = useState(0);
  const events = useRewardData<RewardPage>(eventsUrl('/admin/rewards', kind, page, filters));
  return <div className="max-w-4xl space-y-4">
    <h1 className="text-3xl font-semibold">Rewards &amp; Benefits monitoring</h1>
    {stats.loading && <p role="status">Loading reward totals…</p>}
    {stats.error && <p role="alert" className="text-red">{stats.error}</p>}
    {stats.value && <>
      <div className="grid gap-3 sm:grid-cols-3">
        <div className="card">Certificates {stats.value.totals.certificates}</div>
        <div className="card">Recognition points {stats.value.totals.recognitionPoints}</div>
        <div className="card">Badges {stats.value.totals.badges}</div>
        <div className="card">Active benefits {stats.value.totals.activeBenefits}</div>
        <div className="card">Expired benefits {stats.value.totals.expiredBenefits}</div>
      </div>
      <div className="card"><PolicyStatus policy={stats.value.policy} /></div>
    </>}
    <form className="flex flex-wrap items-end gap-3" onSubmit={event => {
      event.preventDefault(); setFilters({...draft, donor: draft.donor.trim()}); setPage(0);
    }}>
      <label className="min-w-0 text-sm">Donor profile ID
        <input className="inp mt-1" value={draft.donor} onChange={event => setDraft({...draft, donor: event.target.value})} />
      </label>
      <label className="text-sm">Donation from
        <input className="inp mt-1" type="date" value={draft.from} onChange={event => setDraft({...draft, from: event.target.value})} />
      </label>
      <label className="text-sm">Donation through
        <input className="inp mt-1" type="date" value={draft.through} onChange={event => setDraft({...draft, through: event.target.value})} />
      </label>
      <label className="text-sm">Reward category
        <select className="inp mt-1" value={kind} onChange={event => { setKind(event.target.value as Kind | ''); setPage(0); }}>
          <option value="">All rewards</option>
          {Object.entries(categories).map(([value, label]) => <option key={value} value={value}>{label}</option>)}
        </select>
      </label>
      <button className="btn-s" type="submit">Apply filters</button>
    </form>
    <EventList data={events} page={page} setPage={setPage} />
  </div>;
}
