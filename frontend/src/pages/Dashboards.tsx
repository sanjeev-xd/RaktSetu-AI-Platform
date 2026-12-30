import {ArrowUpRight, Boxes, Inbox, Users, ClipboardList, BellRing, Building2} from 'lucide-react';
import {useEffect,useState} from 'react';import {Link} from 'react-router-dom';import {Bar,BarChart,CartesianGrid,Line,LineChart,ResponsiveContainer,Tooltip,XAxis,YAxis} from 'recharts';
import {useStore,THRESHOLD} from '../store';import {DataTable} from '../components/DataTable';
import {ChartCard as Chart} from '../components/ChartCard';
import {EmptyState,LoadingSkeleton,StatCard as Stat} from '../components/ui';import {USE_MOCKS} from '../services/api';import {inventoryService,type InventoryItem} from '../services/inventoryService';import {apiErrorMessage} from '../services/apiErrors';
import {adminService,type AdminDashboard} from '../services/adminService';
export {Stat};

const shortcuts = {
  hospital: [
    {to:'/app/donors', label:'Donors', icon:Users},
    {to:'/app/active', label:'Active requests', icon:ClipboardList},
    {to:'/app/responses', label:'Bank responses', icon:Building2},
  ],
  bank: [
    {to:'/app/inventory', label:'Inventory', icon:Boxes},
    {to:'/app/bank-requests', label:'Hospital requests', icon:Inbox},
    {to:'/app/stock-alerts', label:'Stock alerts', icon:BellRing},
  ],
};
function QuickActions({role}:{role:keyof typeof shortcuts}) {
  return <nav aria-label="Quick actions" className="shortcuts">
    {shortcuts[role].map(({to,label,icon:Icon})=>
      <Link key={to} to={to}>
        <Icon aria-hidden size={20}/>{label}<ArrowUpRight aria-hidden size={16}/>
      </Link>)}
  </nav>;
}

export function HospitalDash(){const {request,reqs,requestsLoading,requestsError,refreshRequests,donors,flow,profile,matches,matchesLoading,matchesError,unreadNotificationCount,notes}=useStore();const m=donors.filter(d=>d.status==='accepted'||d.status==='confirmed').length,active=reqs.filter(r=>r.status==='CREATED'||r.status==='Open'),critical=active.filter(r=>r.urgency==='CRITICAL').length;
return <div className="dashboard"><div className="mb-5 flex flex-wrap items-center justify-between gap-3"><h1 className="text-3xl font-semibold">{profile?.name??'Hospital dashboard'}</h1><div className="flex flex-wrap gap-2"><button className="btn-s" disabled={requestsLoading} onClick={()=>void refreshRequests().catch(()=>undefined)}>{requestsLoading?'Refreshing…':'Refresh requests'}</button><Link to="/app/new" className="btn-p">+ Create blood request</Link></div></div>
<div className="metrics grid grid-cols-2 gap-3 md:grid-cols-5"><Stat l="Active requests" v={requestsLoading?'…':requestsError?'—':active.length}/><Stat l="Critical requests" v={requestsLoading?'…':requestsError?'—':critical} tone="text-red"/>{USE_MOCKS&&<Stat l="Donor matches" v={m}/>}<Stat l="Blood bank matches" v={matchesLoading?'…':matchesError?'—':USE_MOCKS?(flow.bank==='accepted'||flow.bank==='pending'?1:0):matches.length}/></div>
<QuickActions role="hospital"/>
{!requestsLoading && !requestsError && active.length>0 && <section className="card mt-4">
  <h2 className="font-semibold">Active requests by blood group</h2>
  <div className="mt-3 grid gap-3 sm:grid-cols-2">
    {Array.from(new Set(active.map(r=>r.group))).map(group=>{
      const count=active.filter(r=>r.group===group).length;
      return <div key={group} className="flex items-center gap-3 text-sm">
        <b className="w-12">{group}</b><progress aria-label={group} className="h-2 min-w-0 flex-1 accent-red" value={count} max={active.length}/>{count}
      </div>
    })}
  </div>
</section>}
{requestsError&&<p role="alert" className="mt-4 rounded-lg bg-red-50 p-3 text-sm text-red">{requestsError}</p>}{matchesError&&<p role="alert" className="mt-4 rounded-lg bg-red-50 p-3 text-sm text-red">Blood bank matches could not be loaded: {matchesError}</p>}
{requestsLoading?<div className="card mt-4 text-sm text-navy/60">Loading saved requests…</div>:request?<div className="card mt-4"><p className="text-sm text-navy/60">Latest request {request.id} · {request.status??'CREATED'} · {request.createdAt?new Date(request.createdAt).toLocaleString():''}</p><p>{request.group} · {request.component} · {request.units} units · {request.urgency}</p><Link className="text-sm text-red" to="/app/status">View request status</Link></div>:<div className="card mt-4 text-sm text-navy/60">No saved requests yet. Create a request to get started.</div>}
<Link to="/app/notifications" className="card mt-4 block"><p className="font-medium">Alerts · {unreadNotificationCount} unread</p><p className="mt-1 text-sm text-navy/60">{notes[0]?.title?`${notes[0].title}: ${notes[0].text}`:'No new alerts.'}</p></Link></div>}
const inv=[['O+',420],['O-',48],['A+',310],['A-',60],['B+',280],['B-',45],['AB+',90],['AB-',22]].map(([g,u])=>({g,u})),sd=['Mon','Tue','Wed','Thu','Fri','Sat','Sun'].map((d,i)=>({d,supply:[60,55,70,48,66,40,52][i],demand:[52,61,58,63,59,44,50][i]})),risk=[['O-','HIGH','text-red bg-red-50'],['A+','MEDIUM','text-amber-700 bg-amber-50'],['O+','LOW','text-green-700 bg-green-50'],['B+','LOW','text-green-700 bg-green-50']];
export function BloodBankDash(){return USE_MOCKS?<MockBloodBankDash/>:<RealBloodBankDash/>}
function MockBloodBankDash(){const {donations,inventory}=useStore();return <div className="dashboard"><h1 className="mb-4 text-3xl font-semibold">Blood bank overview</h1><QuickActions role="bank"/>
<div className="metrics grid grid-cols-2 gap-3 md:grid-cols-5"><Stat l="Total inventory" v={Object.values(inventory).reduce((a,x)=>a+x.rbc+x.plasma+x.platelets,0).toLocaleString()}/><Stat l="Today’s requests" v={18}/><Stat l="Critical" v={3} tone="text-red"/><Stat l="Successful matches" v={donations}/><Stat l="Low-stock groups" v={Object.values(inventory).filter(x=>x.rbc<20).length}/></div>
<div className="mt-4 grid gap-4 md:grid-cols-2"><Chart t="Inventory by blood group (units)"><BarChart data={Object.entries(inventory).map(([g,v])=>({g,u:v.rbc}))}><CartesianGrid vertical={false} strokeDasharray="3 3"/><XAxis dataKey="g"/><YAxis/><Tooltip/><Bar dataKey="u" fill="#B3122F" radius={[4,4,0,0]}/></BarChart></Chart>
<Chart t="Supply vs demand"><LineChart data={sd}><CartesianGrid vertical={false} strokeDasharray="3 3"/><XAxis dataKey="d"/><YAxis/><Tooltip/><Line dataKey="supply" stroke="#14213D" strokeWidth={2}/><Line dataKey="demand" stroke="#B3122F" strokeWidth={2}/></LineChart></Chart></div>
<div className="card mt-4"><p className="mb-2 font-medium">Blood shortage risk</p><ul className="grid gap-2 sm:grid-cols-4">{risk.map(([g,l,c])=><li key={g} className={`rounded-lg p-3 ${c}`}><span className="font-serif text-xl">{g}</span><br/><span className="text-xs font-medium">{l} RISK</span></li>)}</ul></div></div>}
function RealBloodBankDash(){const [items,setItems]=useState<InventoryItem[]>([]),[loading,setLoading]=useState(true),[error,setError]=useState('');useEffect(()=>{inventoryService.listMine().then(setItems).catch(e=>setError(apiErrorMessage(e))).finally(()=>setLoading(false))},[]);const groups=['O-','O+','A-','A+','B-','B+','AB-','AB+'];const totals=groups.map(g=>({g,u:items.filter(i=>i.bloodGroup===g&&new Date(`${i.expiryDate}T23:59:59`)>=new Date()).reduce((n,i)=>n+i.availableUnits,0)}));const total=totals.reduce((n,i)=>n+i.u,0);return <div className="dashboard"><h1 className="mb-4 text-3xl font-semibold">Blood bank overview</h1><QuickActions role="bank"/>{error&&<p role="alert" className="mb-4 rounded-lg bg-red-50 p-3 text-sm text-red">{error}</p>}{loading?<div className="metrics grid grid-cols-2 gap-3 md:grid-cols-5"><LoadingSkeleton n={5}/></div>:error?null:<><div className="metrics grid grid-cols-2 gap-3 md:grid-cols-4"><Stat l="Unexpired inventory" v={total}/><Stat l="Inventory batches" v={items.length}/><Stat l="Low-stock groups" v={totals.filter(x=>x.u>0&&x.u<THRESHOLD).length}/><Link to="/app/analytics" className="card block">View request and release analytics</Link></div><div className="mt-4"><Chart t="Unexpired inventory by blood group (units)"><BarChart data={totals}><CartesianGrid vertical={false} strokeDasharray="3 3"/><XAxis dataKey="g"/><YAxis/><Tooltip/><Bar dataKey="u" fill="#B3122F" radius={[4,4,0,0]}/></BarChart></Chart></div>{total===0&&<div className="mt-4"><EmptyState title="No unexpired stock recorded" body="Add current blood inventory batches to make them available for matching."/></div>}</>}</div>}
export function AdminDash(){const [data,setData]=useState<AdminDashboard|null>(null),[loading,setLoading]=useState(true),[error,setError]=useState('');const load=()=>{setLoading(true);setError('');adminService.dashboard().then(setData).catch(e=>{setData(null);setError(apiErrorMessage(e))}).finally(()=>setLoading(false))};useEffect(()=>{if(!USE_MOCKS)load();else setLoading(false)},[]);const v=data;
if(USE_MOCKS)return <div className="dashboard"><h1 className="mb-4 text-3xl font-semibold">Admin overview</h1><div role="status" className="card"><p className="font-medium">Live admin data is unavailable in demo mode.</p><p className="mt-1 text-sm text-navy/60">Connect to the authenticated backend to view persisted platform totals and activity.</p></div></div>;
return <div className="dashboard"><div className="mb-4 flex items-center justify-between"><h1 className="text-3xl font-semibold">Admin overview</h1><button className="btn-s" disabled={loading} onClick={load}>{loading?'Loading…':'Refresh'}</button></div>{error&&<p role="alert" className="mb-3 rounded-lg bg-red-50 p-3 text-sm text-red">{error}</p>}
<div className="metrics grid grid-cols-2 gap-3 md:grid-cols-4"><Stat l="Registered donors" v={loading?'…':v?.totalDonors??'—'}/><Stat l="Hospitals" v={loading?'…':v?.totalHospitals??'—'}/><Stat l="Blood banks" v={loading?'…':v?.totalBloodBanks??'—'}/><Stat l="Blood requests" v={loading?'…':v?.totalBloodRequests??'—'}/><Stat l="Pending requests" v={loading?'…':v?.pendingRequests??'—'}/><Stat l="Completed donations" v={loading?'…':v?.completedDonations??'—'}/><Stat l="Available donors" v={loading?'…':v?.availableDonors??'—'}/><Stat l="Unavailable donors" v={loading?'…':v?.unavailableDonors??'—'}/><Stat l="Hospital reviews" v={loading?'…':v?.pendingHospitalVerifications??'—'}/><Stat l="Blood bank reviews" v={loading?'…':v?.pendingBloodBankVerifications??'—'}/></div>
{v && !loading && <div className="mt-4 grid gap-4 lg:grid-cols-2">
  <section className="card">
    <h2 className="font-semibold">Donor availability</h2>
    <div className="mt-4 flex flex-wrap items-center gap-5">
      <div aria-hidden="true" className="availability-ring" style={{background:'conic-gradient(#098469 '+(100*v.availableDonors/Math.max(1,v.availableDonors+v.unavailableDonors))+'%, #e6eaf1 0)'}}/>
      <div><p>{v.availableDonors} available</p><p>{v.unavailableDonors} unavailable</p></div>
    </div>
  </section>
  <section className="card">
    <h2 className="font-semibold">Verification queue</h2>
    <p className="my-3">{v.pendingHospitalVerifications} hospital reviews · {v.pendingBloodBankVerifications} blood bank reviews</p>
    <Link to="/app/verify" className="btn-s">Review profiles →</Link>
  </section>
</div>}
<div className="card mt-4"><div className="mb-2 flex justify-between"><p className="font-medium">Recent platform activity</p><Link to="/app/audit" className="text-sm text-red">View audit log</Link></div>{loading?<p className="text-sm text-navy/60">Loading activity…</p>:error?null:!v?.recentActivities.length?<p className="text-sm text-navy/60">No administrative activity recorded yet.</p>:<ul className="divide-y divide-navy/10">{v.recentActivities.map(a=><li key={a.id} className="py-2 text-sm"><span className="font-medium">{a.action}</span> · {a.targetEntityType} {a.targetEntityId} · {a.adminEmail}<span className="ml-2 text-xs text-navy/50">{new Date(a.actionTimestamp).toLocaleString()}</span></li>)}</ul>}</div></div>}
