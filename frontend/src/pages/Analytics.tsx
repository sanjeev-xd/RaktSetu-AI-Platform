import {useEffect,useState} from 'react';import {Bar,BarChart,CartesianGrid,Legend,Line,LineChart,ResponsiveContainer,Tooltip,XAxis,YAxis} from 'recharts';
import {ChartCard} from '../components/ChartCard';
import BloodBankAnalytics from './BloodBankAnalytics';
import {LoadingSkeleton} from '../components/ui';import {USE_MOCKS} from '../services/api';import {analyticsService,trendService,Filters} from '../services/analyticsService';import {useStore} from '../store';
const G=['All','O+','O-','A+','A-','B+','B-','AB+','AB-'],F:Record<string,string[]>={component:['All','RBC','Plasma','Platelets'],hospital:['All','City Care Hospital','Metro General','Sunrise'],bank:['All','City Care Blood Bank','LifeCare Blood Bank'],urgency:['All','NORMAL','URGENT','CRITICAL']};
const grid=<CartesianGrid vertical={false} strokeDasharray="3 3"/>,R='#B3122F',N='#14213D',Gy='#9CA3AF';
const Ln=({k,n,c=R}:{k:string;n:string;c?:string})=><Line type="monotone" dataKey={k} name={n} stroke={c} strokeWidth={2} dot={false}/>;
function DemoAnalytics(){const {donations,inventory,reqs}=useStore(),[f,setF]=useState<Filters>({days:7,group:'All',component:'All',hospital:'All',bank:'All',urgency:'All'}),[fc,setFc]=useState<any[]>([]),[tr,setTr]=useState<any[]>([]);
useEffect(()=>{analyticsService.forecast(f.days).then(d=>setFc(d.map(x=>({...x,inventory:inventory[x.group]?.rbc??0}))))},[f.days,inventory]);useEffect(()=>{trendService.trend(f).then(setTr)},[f]);
const set=(k:keyof Filters,v:string|number)=>setF({...f,[k]:v}),view=f.group==='All'?fc:fc.filter(d=>d.group===f.group),o=fc.find(d=>d.group==='O-');
if(!fc.length||!tr.length)return <div className="max-w-5xl space-y-3"><LoadingSkeleton n={3}/></div>;
const avg=(k:string)=>tr.length?Math.round(tr.reduce((a,x)=>a+x[k],0)/tr.length*10)/10:0,sel=(k:keyof Filters,l:string,o:string[])=><label key={k} className="text-xs text-navy/60">{l}<select className="inp mt-1 py-1.5" value={String(f[k])} onChange={e=>set(k,e.target.value)}>{o.map(x=><option key={x}>{x}</option>)}</select></label>;
const urg=['NORMAL','URGENT','CRITICAL'].map((u,i)=>({u,n:Math.round(tr.reduce((a,x)=>a+x.emergency,0)*[.4,.35,.25][i])}));
return <div className="max-w-5xl"><h1 className="text-3xl font-semibold">Predict shortages before they happen</h1>
<div className="my-4 grid grid-cols-2 gap-3 md:grid-cols-6"><label className="text-xs text-navy/60">Date range<select className="inp mt-1 py-1.5" value={f.days} onChange={e=>set('days',+e.target.value)}>{[7,14,30].map(d=><option key={d} value={d}>{d} days</option>)}</select></label>{sel('group','Blood group',G)}{sel('component','Component',F.component)}{sel('hospital','Hospital',F.hospital)}{sel('bank','Blood bank',F.bank)}{sel('urgency','Urgency',F.urgency)}</div>
<div className="grid grid-cols-2 gap-3 md:grid-cols-5">{[['Requests created',reqs.length],['Donations recorded',donations],['Avg matching (min)',avg('matchMin')],['Fulfilment %',avg('fulfil')],['Donor response %',avg('response')]].map(([l,v])=><div key={l} className="card p-4"><p className="text-xs text-navy/60">{l}</p><p className="font-serif text-2xl">{v}</p></div>)}</div>
<div className="mt-4 grid gap-4 md:grid-cols-3"><div className="md:col-span-2"><ChartCard t="Demand forecast vs inventory (by blood group)"><BarChart data={view}>{grid}<XAxis dataKey="group"/><YAxis/><Tooltip/><Legend/><Bar dataKey="inventory" name="Current inventory (RBC)" fill={Gy} radius={[4,4,0,0]}/><Bar dataKey="history" name="Historical (7d)" fill={N} radius={[4,4,0,0]}/><Bar dataKey="forecast" name="Forecast" fill={R} radius={[4,4,0,0]}/></BarChart></ChartCard></div>
<div className="card"><p className="text-sm text-navy/60">O− shortage risk</p><p className="font-serif text-2xl text-red">HIGH</p><p className="text-sm">{o?.forecast} units forecast over {f.days} days. Current {o?.inventory} units.</p><p className="mt-2 text-xs text-navy/60">Consider activating donor outreach and inventory coordination.</p></div></div>
<div className="mt-4 grid gap-4 md:grid-cols-2">
<ChartCard t="Supply vs demand"><LineChart data={tr}>{grid}<XAxis dataKey="day" interval="preserveStartEnd"/><YAxis/><Tooltip/><Legend/><Ln k="supply" n="Supply" c={N}/><Ln k="demand" n="Demand"/></LineChart></ChartCard>
<ChartCard t="Successful donor matches"><LineChart data={tr}>{grid}<XAxis dataKey="day" interval="preserveStartEnd"/><YAxis/><Tooltip/><Ln k="matches" n="Matches"/></LineChart></ChartCard>
<ChartCard t="Emergency requests by urgency"><BarChart data={urg}>{grid}<XAxis dataKey="u"/><YAxis/><Tooltip/><Bar dataKey="n" name="Requests" fill={R} radius={[4,4,0,0]}/></BarChart></ChartCard>
<ChartCard t="Average matching time (min)"><LineChart data={tr}>{grid}<XAxis dataKey="day" interval="preserveStartEnd"/><YAxis/><Tooltip/><Ln k="matchMin" n="Minutes" c={N}/></LineChart></ChartCard>
<ChartCard t="Donation trends"><LineChart data={tr}>{grid}<XAxis dataKey="day" interval="preserveStartEnd"/><YAxis/><Tooltip/><Ln k="donations" n="Donations"/></LineChart></ChartCard>
<ChartCard t="Blood bank fulfilment and donor response (%)"><LineChart data={tr}>{grid}<XAxis dataKey="day" interval="preserveStartEnd"/><YAxis domain={[40,100]}/><Tooltip/><Legend/><Ln k="fulfil" n="Fulfilment" c={N}/><Ln k="response" n="Donor response"/></LineChart></ChartCard></div>
<p className="mt-3 text-xs text-navy/60">Charts use sample data that reshapes with the filters. Request, donation and inventory figures are live from this session. Forecasts are statistical estimates for planning, not medical decisions.</p></div>}


function HospitalAnalytics() {
  const {reqs, requestsLoading, requestsError, refreshRequests} = useStore();
  const counts = [
    {status: 'Open', requests: reqs.filter(request => request.status === 'CREATED').length},
    {status: 'Fulfilled', requests: reqs.filter(request => request.status === 'FULFILLED').length},
    {status: 'Cancelled', requests: reqs.filter(request => request.status === 'CANCELLED').length},
  ];
  return <div className="max-w-3xl">
    <div className="mb-4 flex flex-wrap items-center justify-between gap-2">
      <h1 className="text-3xl font-semibold">Hospital request analytics</h1>
      <button type="button" className="btn-s" disabled={requestsLoading}
        onClick={() => void refreshRequests().catch(() => undefined)}>Refresh</button>
    </div>
    {requestsLoading ? <p role="status">Loading saved requests…</p> :
      requestsError ? <p role="alert" className="card">{requestsError}</p> :
      !reqs.length ? <p className="card">No blood requests have been recorded for this hospital.</p> :
      <>
        <dl className="mb-3 grid grid-cols-3 gap-3">{counts.map(row => <div className="card" key={row.status}>
          <dt>{row.status}</dt><dd className="text-xl font-semibold">{row.requests}</dd>
        </div>)}</dl>
        <ChartCard t="Saved requests by current status"><BarChart data={counts}>
          {grid}<XAxis dataKey="status"/><YAxis allowDecimals={false}/><Tooltip/>
          <Bar dataKey="requests" name="Requests" fill={R}/>
        </BarChart></ChartCard>
      </>}
    <p className="mt-4 text-sm text-navy/70">Forecasting is unavailable until a validated model is approved for use.</p>
  </div>;
}

export default function Analytics() {
  const {role} = useStore();
  return USE_MOCKS ? <DemoAnalytics/> : role === 'bank' ? <BloodBankAnalytics/> : <HospitalAnalytics/>;
}
