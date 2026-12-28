import { useEffect, useState } from 'react';
import { api } from '../services/api';

type Assessment = {
  cityKey: string;
  bloodGroup: string;
  component: string;
  weekStart: string;
  risk: string;
  forecastUnits: number;
  usableUnits: number;
  shortageUnits: number;
  expiredUnits?: number;
  expiringUnits?: number;
  fefoReviewQueue?: { lotId: string; units: number; expiryDate: string }[];
  simulatedOutreach?: { donorId: string; rank: number; clinicalEligibility: string }[];
};

type Experimental<T> = {
  apiVersion: string;
  fixture: string;
  synthetic: boolean;
  productionReady: boolean;
  clinicalReviewRequired: boolean;
  data: T;
};

const views = [
  { label: 'Demand and shortage', path: 'shortage/assess' },
  { label: 'Inventory and expiry', path: 'inventory/assess' },
  { label: 'Donor recommendations', path: 'donors/recommend' },
] as const;
const unavailable = 'The experimental service is temporarily unavailable.';
const unsafe = 'Assessment blocked because the synthetic safety checks failed.';
const configuration = 'Experimental service configuration is incomplete. Check the fixture routes and service authentication.';
const endpoint = '/admin/ai/intelligence';

function checked<T>(body: Experimental<T>) {
  if (body?.synthetic !== true || body.productionReady !== false ||
      body.clinicalReviewRequired !== true || body.fixture !== 'synthetic-v1' ||
      body.apiVersion !== 'v1') throw new Error('Unexpected assessment source.');
  return body.data;
}

export default function AiIntelligencePanel() {
  const [view, setView] = useState<(typeof views)[number]>(views[0]);
  const [attempt, setAttempt] = useState(0);
  const [rows, setRows] = useState<Assessment[]>([]);
  const [readiness, setReadiness] = useState('');
  const [error, setError] = useState('');
  const [loading, setLoading] = useState(true);

  useEffect(() => {
    const request = new AbortController();
    setRows([]);
    setError('');
    setReadiness('');
    setLoading(true);

    async function load() {
      try {
        const options = { signal: request.signal };
        const { data: status } = await api.get<{state: string; retryable: boolean}>(
          endpoint + '/status', options);
        if (request.signal.aborted) return;
        if (status?.state !== 'ready' || status.retryable !== false) {
          setError(status?.state === 'disabled' ? 'Experimental assessments are disabled in this mode.'
            : status?.state === 'misconfigured' ? configuration
            : status?.state === 'unavailable' && status.retryable === true ? unavailable : unsafe);
          return;
        }
        const capability = await api.get<Experimental<{ modelActivated: boolean }>>(
          endpoint + '/capabilities', options);
        if (checked(capability.data).modelActivated !== false) throw new Error('Unexpected model state.');
        if (request.signal.aborted) return;
        setReadiness('Fixture service available. Model activation is disabled.');
        const result = await api.post<Experimental<{ assessments: Assessment[] }>>(
          endpoint + '/' + view.path, undefined, options);
        const assessments = checked(result.data).assessments;
        if (!Array.isArray(assessments)) throw new Error('Invalid assessment response.');
        if (!request.signal.aborted) setRows(assessments);
      } catch (cause) {
        if (!request.signal.aborted) {
          setReadiness('');
          const failure = cause as { response?: { status?: number }; isAxiosError?: boolean };
          const status = failure?.response?.status;
          setError(status === 401 || status === 403 ? 'Administrator access is required.'
            : status === 404 ? configuration
            : status === 502 || status === 503 || status === 504 || (!status && failure?.isAxiosError) ? unavailable
            : unsafe);
        }
      } finally {
        if (!request.signal.aborted) setLoading(false);
      }
    }

    void load();
    return () => request.abort();
  }, [view, attempt]);

  return <section aria-label="Experimental AI intelligence" aria-busy={loading} className="space-y-4">
    <header>
      <h2 className="text-xl font-semibold">Experimental AI intelligence</h2>
      <p className="text-sm text-navy/70">Synthetic fixture synthetic-v1. Advisory only. Clinical review required.</p>
      {readiness && <p role="status" className="text-sm">{readiness}</p>}
    </header>
    {readiness && !error && <div className="flex flex-wrap gap-2" aria-label="Assessment">
      {views.map(option => <button key={option.path} type="button" aria-pressed={view === option}
        className="rounded-lg border border-navy/20 px-3 py-2 text-sm aria-pressed:bg-red-50"
        onClick={() => setView(option)}>{option.label}</button>)}
    </div>}
    {loading && <p role="status">Loading synthetic assessment…</p>}
    {error && <div><p role="alert">{error}</p>{error === unavailable && <button type="button" className="btn-p"
      onClick={() => setAttempt(value => value + 1)}>Retry</button>}</div>}
    {!loading && !error && rows.length === 0 && <p>No synthetic assessments are available.</p>}
    <div className="grid gap-4 md:grid-cols-2">
      {rows.map(row => <article key={[row.cityKey, row.bloodGroup, row.component, row.weekStart].join('/')}
        className="rounded-lg border border-navy/10 p-4">
        <h3 className="font-semibold">{row.cityKey} · {row.bloodGroup.replace(/_/g, ' ')} · {row.component}</h3>
        <p className="text-sm">Week starting {row.weekStart} · {row.risk} shortage risk</p>
        <dl className="mt-2 grid grid-cols-2 gap-2 text-sm">
          <div><dt>Fixture demand estimate</dt><dd>{row.forecastUnits} units</dd></div>
          <div><dt>Usable stock</dt><dd>{row.usableUnits} units</dd></div>
          <div><dt>Estimated shortage</dt><dd>{row.shortageUnits} units</dd></div>
          {row.expiredUnits !== undefined && <div><dt>Expired stock</dt><dd>{row.expiredUnits} units</dd></div>}
          {row.expiringUnits !== undefined && <div><dt>Expiring stock</dt><dd>{row.expiringUnits} units</dd></div>}
        </dl>
        {row.fefoReviewQueue && <div className="mt-2 text-sm"><h4 className="font-medium">First-expiring stock for review</h4>
          {row.fefoReviewQueue.length ? <ul>{row.fefoReviewQueue.map(lot =>
            <li key={lot.lotId}>{lot.lotId} · {lot.units} units · expires {lot.expiryDate}</li>)}</ul> : <p>No lots to review.</p>}
        </div>}
        {row.simulatedOutreach && <div className="mt-2 text-sm"><h4 className="font-medium">Simulated donor candidates</h4>
          {row.simulatedOutreach.length ? <ol>{row.simulatedOutreach.map(donor =>
            <li key={donor.donorId}>{donor.donorId} · eligibility undetermined</li>)}</ol> : <p>No candidates in this fixture.</p>}
        </div>}
      </article>)}
    </div>
  </section>;
}
