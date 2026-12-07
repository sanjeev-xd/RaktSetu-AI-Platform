import {useEffect, useRef, useState, type FormEvent} from 'react';
import {isAxiosError} from 'axios';
import {Bar, BarChart, CartesianGrid, Legend, Tooltip, XAxis, YAxis} from 'recharts';
import {ChartCard} from '../components/ChartCard';
import {api} from '../services/api';
import {apiErrorMessage} from '../services/apiErrors';

interface BankAnalyticsReport {
  asOf: string;
  historyFrom: string;
  expiryThrough: string;
  inventoryBatches: number;
  availableUnits: number;
  expiringUnits: number;
  expiredUnits: number;
  assignments: number;
  releasedUnits: number;
  stock: {bloodGroup: string; component: string; units: number}[];
  daily: {date: string; assignments: number; requestedUnits: number; releasedUnits: number; collectedUnits: number | null}[];
  collectedUnits: number | null;
  forecastStatus: 'NO_VALIDATED_MODEL';
}

const groupLabel = (group: string) => group.replace('_POSITIVE', '+').replace('_NEGATIVE', '−');

export default function BloodBankAnalytics({intakeOnly = false}: {intakeOnly?: boolean}) {
  const [report, setReport] = useState<BankAnalyticsReport | null>(null);
  const [error, setError] = useState('');
  const [revision, setRevision] = useState(0);
  const [saving, setSaving] = useState(false);
  const [saveError, setSaveError] = useState('');
  const [saved, setSaved] = useState(false);
  const submission = useRef<{key: string; id: string} | null>(null);

  useEffect(() => {
    const controller = new AbortController();
    api.get<BankAnalyticsReport>('/blood-banks/me/analytics', {signal: controller.signal})
      .then(({data}) => { if (!controller.signal.aborted) setReport(data); })
      .catch(cause => {
        if (!controller.signal.aborted) {
          setError(isAxiosError(cause) && cause.response?.status === 403
            ? 'A verified blood bank profile is required. Check your verification status in Profile.'
            : apiErrorMessage(cause));
        }
      });
    return () => controller.abort();
  }, [revision]);

  function refresh() {
    setError('');
    setReport(null);
    setRevision(value => value + 1);
  }

  async function recordIntake(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if (saving) return;
    const form = event.currentTarget;
    const values = new FormData(form);
    const collectedOn = String(values.get('collectedOn'));
    const units = Number(values.get('units'));
    const key = `${collectedOn}:${units}`;
    if (submission.current?.key !== key) submission.current = {key, id: crypto.randomUUID()};
    setSaving(true);
    setSaveError('');
    setSaved(false);
    try {
      await api.post('/blood-banks/me/analytics/donation-intake', {id: submission.current.id, collectedOn, units});
      submission.current = null;
      form.reset();
      setSaved(true);
      refresh();
    } catch (cause) {
      setSaveError(apiErrorMessage(cause));
    } finally {
      setSaving(false);
    }
  }

  return <div className="max-w-6xl">
    <div className="mb-4 flex flex-wrap items-center justify-between gap-2">
      <h1 className="text-3xl font-semibold">{intakeOnly ? 'Donation intake' : 'Blood bank analytics'}</h1>
      <button type="button" className="btn-s" onClick={refresh} disabled={!report && !error}>Refresh</button>
    </div>
    {error && <p role="alert" className="card">{error}</p>}
    {saved && <p role="status" className="card">Donation intake recorded.</p>}
    {!report && !error && <p role="status">Loading blood bank analytics…</p>}
    {report && <>
      {!intakeOnly && <>
      <p className="mb-4 text-sm text-navy/70">Activity from {report.historyFrom} through {report.asOf}. Stock is a current snapshot.</p>
      <dl className="grid grid-cols-2 gap-3 md:grid-cols-5">
        {([
          ['Available units', report.availableUnits],
          [`Units expiring through ${report.expiryThrough}`, report.expiringUnits],
          ['Expired units still recorded', report.expiredUnits],
          ['Incoming assignments', report.assignments],
          ['Units released', report.releasedUnits],
        ] as const).map(([label, value]) => <div className="card" key={label}>
          <dt className="text-sm text-navy/70">{label}</dt><dd className="text-2xl font-semibold">{value}</dd>
        </div>)}
      </dl>
      <section className="mt-4" aria-label="Request and release activity">
        {report.assignments || report.releasedUnits ? <>
          <ChartCard t="Requested and released units by day">
            <BarChart data={report.daily}>
              <CartesianGrid vertical={false} strokeDasharray="3 3"/>
              <XAxis dataKey="date" tickFormatter={date => date.slice(5)} minTickGap={16}/>
              <YAxis allowDecimals={false}/><Tooltip/><Legend/>
              <Bar dataKey="requestedUnits" name="Requested units" fill="#14213D"/>
              <Bar dataKey="releasedUnits" name="Released units" fill="#B3122F"/>
            </BarChart>
          </ChartCard>
          <p className="mt-2 text-sm text-navy/70">Requested units reflect the full request quantity when an assignment reaches this bank. Releases count units this bank actually issued.</p>
          <details className="card mt-3">
            <summary className="cursor-pointer">View daily activity as a table</summary>
            <table className="mt-2 w-full text-left text-sm">
              <thead><tr><th scope="col">Date</th><th scope="col">Assignments</th><th scope="col">Requested units</th><th scope="col">Released units</th></tr></thead>
              <tbody>{report.daily.map(row => <tr key={row.date}><td>{row.date}</td><td>{row.assignments}</td><td>{row.requestedUnits}</td><td>{row.releasedUnits}</td></tr>)}</tbody>
            </table>
          </details>
        </> : <p className="card">No request assignments or blood releases were recorded in this period.</p>}
      </section>
      <section className="card mt-4">
        <h2 className="font-semibold">Available units by blood group and component</h2>
        {report.stock.length ? <table className="mt-2 w-full text-left text-sm">
          <thead><tr><th scope="col">Blood group</th><th scope="col">Component</th><th scope="col">Units</th></tr></thead>
          <tbody>{report.stock.map(row => <tr key={`${row.bloodGroup}-${row.component}`}>
            <td>{groupLabel(row.bloodGroup)}</td><td>{row.component}</td><td>{row.units}</td>
          </tr>)}</tbody>
        </table> : <p className="mt-2 text-sm text-navy/70">{report.inventoryBatches ? 'No unexpired units are available.' : 'No inventory batches have been recorded yet.'}</p>}
      </section>
      {report.forecastStatus === 'NO_VALIDATED_MODEL' && <section className="card mt-4">
        <h2 className="font-semibold">Forecasting</h2>
        <p className="mt-2 text-sm text-navy/70">Forecasting is unavailable until a validated model is approved for use.</p>
      </section>}
      </>}
      <section className="card mt-4">
        <h2 className="font-semibold">Collected units</h2>
        {report.collectedUnits === null ? <p className="mt-2 text-sm text-navy/70">Donation intake storage is unavailable. A database migration is required.</p> : <>
          <p className="mt-2 text-sm text-navy/70">{report.collectedUnits
            ? `${report.collectedUnits} units recorded from ${report.historyFrom} through ${report.asOf}.`
            : 'No donation intake was recorded in this period.'}</p>
          {!!report.collectedUnits && <>
            {!intakeOnly && <ChartCard t="Collected units by day">
              <BarChart data={report.daily}>
                <CartesianGrid vertical={false} strokeDasharray="3 3"/>
                <XAxis dataKey="date" tickFormatter={date => date.slice(5)} minTickGap={16}/>
                <YAxis allowDecimals={false}/><Tooltip/>
                <Bar dataKey="collectedUnits" name="Collected units" fill="#B3122F"/>
              </BarChart>
            </ChartCard>}
            <ul className="mt-2 text-sm" aria-label="Recorded collection dates">
              {report.daily.filter(row => row.collectedUnits).map(row => <li key={row.date}>{row.date} · {row.collectedUnits} units</li>)}
            </ul>
          </>}
          {intakeOnly && <form className="mt-4 grid max-w-lg gap-3" onSubmit={recordIntake}>
            <p className="text-sm text-navy/70">Record collected units here and manage usable stock in Inventory. Enter aggregate units without donor details.</p>
            <label>Collection date<input type="date" className="inp" name="collectedOn" required max={report.asOf} defaultValue={report.asOf}/></label>
            <label>Units collected<input type="number" className="inp" name="units" min="1" max="1000" required/></label>
            {saveError && <p role="alert">{saveError}</p>}
            <button type="submit" className="btn-s justify-self-start" disabled={saving}>{saving ? 'Recording…' : 'Record intake'}</button>
          </form>}
        </>}
      </section>
    </>}
  </div>;
}
