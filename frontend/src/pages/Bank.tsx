import {useEffect,useRef,useState} from 'react';import {Link} from 'react-router-dom';import {Check,Loader2,Circle} from 'lucide-react';import {ConfirmationModal,EmptyState,LoadingSkeleton,Modal,StatusBadge,useDelay} from '../components/ui';import {useStore,THRESHOLD,Stock} from '../store';import {USE_MOCKS} from '../services/api';import {inventoryService,type InventoryItem} from '../services/inventoryService';import {apiErrorMessage} from '../services/apiErrors';import {getAccessToken} from '../services/authSession';import {bloodBankRequestService,type BankAssignmentDecision,type BankRequestAssignment,type BloodBankReleaseHistory,type HospitalBankAssignment} from '../services/bloodBankRequestService';import {assignmentStatusText,decideAndApply} from '../services/assignmentUi';import {mockWorkflowEnabled,reconcileAssignmentsAfterConfirmedRelease} from '../services/bankPageUi';import {requestService,type BloodRequest} from '../services/requestService';import {fromBackendBloodGroup,fromBackendComponent} from '../services/requestMapping';
const status=(u:number)=>u<THRESHOLD/2?'CRITICAL':u<THRESHOLD?'LOW STOCK':'OK',trend:Record<string,string>={'O-':'↓','O+':'↑','A-':'→','A+':'↑','B-':'↓','B+':'→','AB-':'↓','AB+':'↑'};
export function BankInventory(){return USE_MOCKS?<MockBankInventory/>:<RealBankInventory/>}
function MockBankInventory(){const {inventory,updateStock,role}=useStore(),ready=useDelay(),[g,setG]=useState('O-'),[k,setK]=useState<keyof Stock>('rbc'),[n,setN]=useState(1),[why,setWhy]=useState('Donation received'),[err,setErr]=useState('');
const sign=why.startsWith('Donation')||why.startsWith('Transfer in')?1:-1,go=()=>{if(!(n>0))return setErr('Enter a positive number of units.');if(sign<0&&inventory[g][k]<n)return setErr('Not enough stock for this change.');setErr('');updateStock(g,k,sign*n)};
if(!ready)return <div className="grid grid-cols-2 gap-3 md:grid-cols-4"><LoadingSkeleton n={4}/></div>;
return <div className="max-w-5xl"><h1 className="mb-4 text-3xl font-semibold">Blood inventory</h1>
<div className="grid grid-cols-2 gap-3 md:grid-cols-4">{Object.entries(inventory).map(([b,s])=>{const st=status(s.rbc);return <div key={b} className="card"><div className="flex justify-between"><span className="font-serif text-xl">{b}</span><StatusBadge s={st==='OK'?'LOW':st==='CRITICAL'?'HIGH':'MEDIUM'}/></div><p className="text-2xl">{s.rbc}<span className="text-sm text-navy/60"> units {trend[b]}</span></p><p className="text-xs text-navy/60">Minimum {THRESHOLD} · {st}</p></div>})}</div>
<div className="card mt-4 overflow-x-auto"><table className="w-full text-left text-sm"><thead><tr className="border-b border-navy/10"><th className="p-2">Group</th><th>RBC</th><th>Plasma</th><th>Platelets</th></tr></thead><tbody>{Object.entries(inventory).map(([b,s])=><tr key={b} className="border-b border-navy/5"><td className="p-2 font-medium">{b}</td><td>{s.rbc}</td><td>{s.plasma}</td><td>{s.platelets}</td></tr>)}</tbody></table></div>
<div className={`card mt-4 ${role==='admin'?'hidden':''}`}><p className="mb-3 font-medium">Update inventory</p><div className="grid gap-2 sm:grid-cols-5"><select aria-label="Blood group" className="inp" value={g} onChange={e=>setG(e.target.value)}>{Object.keys(inventory).map(x=><option key={x}>{x}</option>)}</select><select aria-label="Component" className="inp" value={k} onChange={e=>setK(e.target.value as keyof Stock)}><option value="rbc">RBC</option><option value="plasma">Plasma</option><option value="platelets">Platelets</option></select>
<input aria-label="Units" type="number" className="inp" value={n} onChange={e=>setN(+e.target.value)}/><select aria-label="Reason" className="inp" value={why} onChange={e=>setWhy(e.target.value)}>{['Donation received','Transfer in','Allocation','Expiry','Hospital fulfilment'].map(x=><option key={x}>{x}</option>)}</select><button className="btn-p" onClick={go}>Apply</button></div>{err&&<p role="alert" className="mt-2 text-sm text-red">{err}</p>}</div></div>}
function RealBankInventory(){
const [items,setItems]=useState<InventoryItem[]>([]),[loading,setLoading]=useState(true),[saving,setSaving]=useState(false),[error,setError]=useState('');
const [form,setForm]=useState({bloodGroup:'O-',component:'RBC',availableUnits:1,expiryDate:new Date(Date.now()+30*86400000).toISOString().slice(0,10)});
const [edits,setEdits]=useState<Record<string,number>>({});
const load=async()=>{setLoading(true);setError('');try{const result=await inventoryService.listMine();setItems(result);setEdits(Object.fromEntries(result.map(row=>[row.id,row.availableUnits])))}catch(e){setError(apiErrorMessage(e))}finally{setLoading(false)}};
useEffect(()=>{void load()},[]);
const add=async()=>{if(!Number.isInteger(form.availableUnits)||form.availableUnits<0){setError('Available units must be a non-negative whole number.');return}setSaving(true);setError('');try{const created=await inventoryService.add(form);setItems(current=>[created,...current]);setEdits(current=>({...current,[created.id]:created.availableUnits}))}catch(e){setError(apiErrorMessage(e))}finally{setSaving(false)}};
const update=async(id:string)=>{const value=edits[id];if(!Number.isInteger(value)||value<0){setError('Available units must be a non-negative whole number.');return}setSaving(true);setError('');try{const updated=await inventoryService.updateUnits(id,value);setItems(current=>current.map(row=>row.id===id?updated:row))}catch(e){setError(apiErrorMessage(e))}finally{setSaving(false)}};
return <div className="max-w-5xl"><div className="mb-4 flex items-center justify-between"><h1 className="text-3xl font-semibold">Blood inventory</h1><button className="btn-s" disabled={loading} onClick={()=>void load()}>Refresh</button></div>
<p className="mb-4 text-sm text-navy/60">Only verified blood banks can manage inventory. Matches show available stock and never reserve or deduct units.</p>
{error&&<p role="alert" className="mb-4 rounded-lg bg-red-50 p-3 text-sm text-red">{error}</p>}
{loading?<div className="space-y-3" aria-busy><LoadingSkeleton n={3}/><p className="text-sm text-navy/60">Loading inventory…</p></div>:items.length===0?<EmptyState title="No inventory batches" body="Add a blood group, component, available unit count and expiry date to begin matching."/>:<div className="card mb-4 overflow-x-auto"><table className="w-full text-left text-sm"><thead><tr className="border-b border-navy/10"><th className="p-2">Group</th><th>Component</th><th>Available units</th><th>Expires</th><th>Updated</th><th/></tr></thead><tbody>{items.map(item=><tr key={item.id} className="border-b border-navy/5"><td className="p-2">{item.bloodGroup}</td><td>{item.component}</td><td><input aria-label={`${item.bloodGroup} ${item.component} available units`} type="number" min="0" step="1" className="inp w-28" value={edits[item.id]??item.availableUnits} onChange={e=>setEdits(current=>({...current,[item.id]:Number(e.target.value)}))}/></td><td>{item.expiryDate}</td><td>{new Date(item.updatedAt).toLocaleDateString()}</td><td><button className="btn-s" disabled={saving||edits[item.id]===item.availableUnits} onClick={()=>void update(item.id)}>Save units</button></td></tr>)}</tbody></table></div>}
<div className="card"><h2 className="mb-3 font-medium">Add inventory batch</h2><div className="grid gap-2 sm:grid-cols-5"><select aria-label="Blood group" className="inp" value={form.bloodGroup} onChange={e=>setForm({...form,bloodGroup:e.target.value})}>{['O-','O+','A-','A+','B-','B+','AB-','AB+'].map(group=><option key={group}>{group}</option>)}</select><select aria-label="Component" className="inp" value={form.component} onChange={e=>setForm({...form,component:e.target.value})}>{['RBC','Plasma','Platelets'].map(component=><option key={component}>{component}</option>)}</select><input aria-label="Available units" type="number" min="0" step="1" className="inp" value={form.availableUnits} onChange={e=>setForm({...form,availableUnits:Number(e.target.value)})}/><input aria-label="Expiry date" type="date" className="inp" value={form.expiryDate} onChange={e=>setForm({...form,expiryDate:e.target.value})}/><button className="btn-p" disabled={saving} onClick={()=>void add()}>{saving?'Saving…':'Add batch'}</button></div></div></div>
}
export function BankRequests(){
  const [rows,setRows]=useState<BankRequestAssignment[]>([]),[loading,setLoading]=useState(true),[error,setError]=useState(''),[success,setSuccess]=useState(''),[authRequired,setAuthRequired]=useState(false),[busy,setBusy]=useState(''),[releaseTarget,setReleaseTarget]=useState<BankRequestAssignment|null>(null);
  const releaseInFlight=useRef(false);
  const load=async()=>{if(!getAccessToken()){setAuthRequired(true);setRows([]);setLoading(false);return}setAuthRequired(false);setLoading(true);setError('');try{setRows(await bloodBankRequestService.listForBank())}catch(e){setError(apiErrorMessage(e))}finally{setLoading(false)}};
  useEffect(()=>{void load()},[]);
  const decide=async(id:string,decision:BankAssignmentDecision)=>{setBusy(id);setError('');setSuccess('');try{await decideAndApply(()=>bloodBankRequestService.decide(id,decision),saved=>setRows(current=>current.map(row=>row.assignmentId===saved.assignmentId?saved:row)))}catch(e){setError(apiErrorMessage(e))}finally{setBusy('')}};
  const confirmRelease=async()=>{
    if(!releaseTarget||releaseInFlight.current||releaseTarget.status!=='ACCEPTED')return;
    if(USE_MOCKS){setError('Blood release requires the live backend and is unavailable in mock mode.');return}
    const target=releaseTarget;
    releaseInFlight.current=true;setBusy(target.assignmentId);setError('');setSuccess('');
    try{
      const released=await bloodBankRequestService.confirmRelease(target.assignmentId, target.units);
      setReleaseTarget(null);
      const [assignmentRefresh,inventoryRefresh]=await Promise.allSettled([
        bloodBankRequestService.listForBank(),inventoryService.listMine(),
      ]);
      if(assignmentRefresh.status==='fulfilled')setRows(assignmentRefresh.value);
      else setRows(current=>reconcileAssignmentsAfterConfirmedRelease(current,released));
      if(assignmentRefresh.status==='fulfilled'&&inventoryRefresh.status==='fulfilled'){
        setSuccess(`Blood release confirmed for ${released.requestCode}: ${released.releasedUnits} units released. Assignments and ${inventoryRefresh.value.length} inventory batches refreshed.`);
      }else{
        setSuccess(`Blood release confirmed for ${released.requestCode}: ${released.releasedUnits} units released.`);
        const refreshIssues:string[]=[],refreshActions:string[]=[];
        if(assignmentRefresh.status==='rejected'){refreshIssues.push('assignment data was reconciled locally from the confirmed release');refreshActions.push('Use Refresh to verify assignments.')}
        if(inventoryRefresh.status==='rejected'){refreshIssues.push('inventory data could not be refreshed');refreshActions.push('Open Inventory and refresh stock.')}
        setError(`Release succeeded, but ${refreshIssues.join(' and ')}. The release was not retried automatically. ${refreshActions.join(' ')}`);
      }
    }catch(e){setError(apiErrorMessage(e))}
    finally{releaseInFlight.current=false;setBusy('')}
  };
  return <div className="max-w-3xl"><div className="mb-4 flex items-center justify-between"><h1 className="text-3xl font-semibold">Hospital requests</h1><button className="btn-s" disabled={loading||!!busy} onClick={()=>void load()}>Refresh</button></div>
    {authRequired&&<div className="card mb-3"><p className="font-medium">Sign in to view assigned requests</p><Link className="mt-2 inline-block text-sm text-red" to="/login">Go to sign in</Link></div>}
    {success&&<p role="status" aria-live="polite" className="mb-3 rounded-lg bg-green-50 p-3 text-sm text-green-800">{success} <Link className="font-medium underline" to="/app/allocations">View release history</Link></p>}
    {error&&<p role="alert" className="mb-3 rounded-lg bg-red-50 p-3 text-sm text-red">{error}</p>}
    {loading?<div className="card" aria-busy="true"><LoadingSkeleton n={2}/><p className="mt-2 text-sm text-navy/60">Loading assigned hospital requests…</p></div>:!authRequired&&!error&&rows.length===0?<EmptyState title="No hospital requests yet" body="Requests assigned to this verified blood bank will appear here."/>:!authRequired&&rows.length>0&&<div className="space-y-3">{rows.map(row=>{const state=assignmentStatusText(row.status);return <article className="card" key={row.assignmentId}><div className="flex flex-wrap items-start justify-between gap-2"><div><p className="font-medium">{row.requestCode} · {row.hospitalName}</p><p className="text-sm text-navy/60">{row.city} · {row.urgency}</p></div><span className="rounded-full bg-navy/5 px-3 py-1 text-sm font-medium">{state.label}</span></div><p className="mt-3">{fromBackendBloodGroup(row.bloodGroup)} · {fromBackendComponent(row.component)} · {row.units} units</p><p className="mt-1 text-sm text-navy/70">{state.detail}</p><p className="mt-2 text-xs text-navy/50">Assigned {new Date(row.createdAt).toLocaleString()}{row.respondedAt?` · Responded ${new Date(row.respondedAt).toLocaleString()}`:''}</p>{row.status==='PENDING'&&<div className="mt-4 flex gap-2"><button className="btn-p" disabled={!!busy} onClick={()=>void decide(row.assignmentId,'ACCEPTED')}>{busy===row.assignmentId?'Saving…':'Accept willingness'}</button><button className="btn-s" disabled={!!busy} onClick={()=>void decide(row.assignmentId,'REJECTED')}>Reject</button></div>}{row.status==='ACCEPTED'&&!USE_MOCKS&&<button className="btn-p mt-4" disabled={!!busy} onClick={()=>setReleaseTarget(row)}>Confirm Blood Release</button>}</article>})}</div>}
    <Modal open={!!releaseTarget} title="Confirm blood release" onClose={()=>{if(!releaseInFlight.current)setReleaseTarget(null)}}>
      {releaseTarget&&<>
        <p className="text-sm text-navy/70">Confirm that the blood has been physically released for this request. This action deducts inventory and cannot be undone through the application.</p>
        <dl className="mt-4 grid grid-cols-2 gap-3 text-sm">
          <div><dt className="text-navy/60">Request</dt><dd className="font-medium">{releaseTarget.requestCode}</dd></div>
          <div><dt className="text-navy/60">Hospital</dt><dd className="font-medium">{releaseTarget.hospitalName}</dd></div>
          <div><dt className="text-navy/60">Blood group</dt><dd className="font-medium">{fromBackendBloodGroup(releaseTarget.bloodGroup)}</dd></div>
          <div><dt className="text-navy/60">Component</dt><dd className="font-medium">{fromBackendComponent(releaseTarget.component)}</dd></div>
          <div><dt className="text-navy/60">Requested quantity</dt><dd className="font-medium">{releaseTarget.units} units</dd></div>
        </dl>
        <div className="mt-5 flex justify-end gap-2">
          <button className="btn-s" disabled={!!busy} onClick={()=>setReleaseTarget(null)}>Cancel</button>
          <button className="btn-p" disabled={!!busy} onClick={()=>void confirmRelease()}>{busy===releaseTarget.assignmentId?'Recording release…':'Confirm release'}</button>
        </div>
      </>}
    </Modal>
  </div>;
}
export function StockAlerts(){return USE_MOCKS?<MockStockAlerts/>:<RealStockAlerts/>}
function MockStockAlerts(){const {inventory}=useStore(),a=Object.entries(inventory).filter(([,s])=>s.rbc<THRESHOLD);
return <div className="max-w-xl"><h1 className="mb-4 text-3xl font-semibold">Stock alerts</h1>{!a.length?<EmptyState title="No low-stock alerts" body="All groups are above their minimum threshold."/>:<ul className="space-y-3">{a.map(([g,s])=>{const c=status(s.rbc)==='CRITICAL';return <li key={g} className={`card ${c?'border-red/40':'border-amber-300'}`}><p className="font-medium">{c?'🔴 Critical stock alert':'🟠 Low stock alert'}</p><p className="text-sm">{g} RBC inventory is {c?'below the critical level':'approaching the minimum threshold'}. Current {s.rbc} units · minimum {THRESHOLD}.</p></li>})}</ul>}</div>}
function RealStockAlerts(){const [items,setItems]=useState<InventoryItem[]>([]),[loading,setLoading]=useState(true),[error,setError]=useState('');useEffect(()=>{inventoryService.listMine().then(setItems).catch(e=>setError(apiErrorMessage(e))).finally(()=>setLoading(false))},[]);const rows=items.filter(x=>x.availableUnits<THRESHOLD&&new Date(`${x.expiryDate}T23:59:59`)>=new Date());return <div className="max-w-xl"><h1 className="mb-4 text-3xl font-semibold">Stock alerts</h1>{error&&<p role="alert" className="mb-3 rounded-lg bg-red-50 p-3 text-sm text-red">{error}</p>}{loading?<div className="card" aria-busy><LoadingSkeleton n={3}/><p className="text-sm text-navy/60">Loading saved inventory…</p></div>:!rows.length?<EmptyState title="No low-stock batches" body="No unexpired inventory batch is currently below the 20 unit alert threshold."/>:<ul className="space-y-3">{rows.map(item=><li key={item.id} className={`card ${item.availableUnits<10?'border-red/40':'border-amber-300'}`}><p className="font-medium">{item.availableUnits<10?'🔴 Critical stock alert':'🟠 Low stock alert'}</p><p className="text-sm">{item.bloodGroup} {item.component} has {item.availableUnits} units · expires {item.expiryDate} · alert threshold {THRESHOLD}.</p></li>)}</ul>}</div>}
function DirectFulfillment({request, refresh}: {
  request: BloodRequest;
  refresh: () => Promise<unknown>;
}) {
  const received = request.directReceivedUnits ?? 0;
  const [open, setOpen] = useState(false);
  const [total, setTotal] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const units = Number(total);
  const valid = Number.isInteger(units) && units > received && units <= request.units;

  async function confirm() {
    setBusy(true);
    setError('');
    try {
      await requestService.confirmDirectFulfillment(request.id, units);
    } catch (failure) {
      setError(apiErrorMessage(failure));
      setBusy(false);
      return;
    }
    setOpen(false);
    setBusy(false);
    try {
      await refresh();
    } catch {
      setError('Receipt saved. Refresh Request Status to see the updated total.');
    }
  }

  return <div className="card mt-4">
    <p className="text-sm">Directly received: {received} of {request.units} requested units</p>
    <button type="button" className="btn-s mt-3" onClick={() => {
      setTotal('');
      setError('');
      setOpen(true);
    }}>Confirm direct fulfillment</button>
    {error && !open && <p role="alert" className="mt-2 text-sm text-red">{error}</p>}
    {open && <Modal open title="Confirm direct fulfillment" onClose={() => { if (!busy) setOpen(false); }}>
      <p className="mb-3 text-sm">Enter the total units the hospital has actually received directly for {request.id}, including any already recorded. The request closes once all {request.units} units are confirmed.</p>
      <label className="block text-sm">Total units received
        <input className="inp mt-1" type="number" min={received + 1} max={request.units}
          step={1} value={total} disabled={busy} onChange={event => setTotal(event.target.value)} />
      </label>
      {error && <p role="alert" className="mt-2 text-sm text-red">{error}</p>}
      <div className="mt-4 flex gap-2">
        <button type="button" className="btn-s" disabled={busy} onClick={() => setOpen(false)}>Back</button>
        <button type="button" className="btn-p" disabled={!valid || busy} onClick={() => void confirm()}>
          {busy ? 'Saving…' : 'Confirm received units'}
        </button>
      </div>
    </Modal>}
  </div>;
}

export function RequestStatus(){const {request,flow,requestsLoading,requestsError,refreshRequests,matches,matchesLoading,matchesError,refreshMatches}=useStore();
const status = request?.status?.toUpperCase();
const closedMessage = status === 'FULFILLED' ? 'This blood request has been fulfilled.'
  : status === 'CANCELLED' ? 'This blood request has been cancelled.' : null;
if(!USE_MOCKS){if(requestsLoading)return <div className="card" aria-busy="true"><LoadingSkeleton n={1}/><p className="text-sm text-navy/60">Loading saved request status…</p></div>;if(requestsError)return <div className="max-w-2xl"><h1 className="mb-3 text-3xl font-semibold">Request status</h1><p role="alert" className="mb-3 rounded-lg bg-red-50 p-3 text-sm text-red">{requestsError}</p><button className="btn-p" onClick={()=>void refreshRequests().catch(()=>undefined)}>Retry</button></div>;if(!request)return <EmptyState title="No saved request" body="Requests created by this hospital will appear here after they are saved."/>;return <div className="max-w-2xl"><div className="mb-4 flex items-center justify-between"><h1 className="text-3xl font-semibold">Request status</h1><button className="btn-s" disabled={requestsLoading} onClick={()=>void refreshRequests().catch(()=>undefined)}>Refresh</button></div><div className="card"><p className="font-medium">{request.id} · {request.status??'CREATED'}</p><p className="mt-2">{request.group} · {request.component} · {request.units} units · {request.urgency}</p><p className="mt-1 text-sm text-navy/60">{request.hospital} · {request.city}</p><p className="mt-3 text-xs text-navy/60">Created {request.createdAt?new Date(request.createdAt).toLocaleString():'time unavailable'}</p></div>
{closedMessage ? <p className="card mt-4" role="status">{closedMessage}</p> : <>
{status === 'CREATED' && <DirectFulfillment key={request.id} request={request} refresh={refreshRequests} />}
<div className="mt-4 flex items-center justify-between"><h2 className="text-xl font-medium">Verified blood bank matches</h2><button className="btn-s" disabled={matchesLoading} onClick={()=>void refreshMatches(request.id)}>Refresh matches</button></div><p className="mb-3 text-xs text-navy/60">Availability is indicative only. Matches never reserve or deduct stock; final compatibility and issue decisions belong to qualified blood-bank staff.</p>{matchesError&&<p role="alert" className="mb-3 rounded-lg bg-red-50 p-3 text-sm text-red">{matchesError}</p>}{matchesLoading?<div className="card" aria-busy><LoadingSkeleton n={2}/><p className="text-sm text-navy/60">Checking verified bank inventory…</p></div>:!matches.length?<EmptyState title="No compatible inventory found" body="No verified bank has unexpired matching stock for this request in the hospital city."/>:<ul className="space-y-3">{matches.map((match,index)=><li className="card" key={`${match.bloodBankProfileId}-${match.bloodGroup}-${index}`}><div className="flex items-start justify-between gap-2"><div><p className="font-medium">{match.name}</p><p className="text-sm text-navy/60">{match.city} · {match.bloodGroup} {match.component} · nearest expiry {match.nearestExpiryDate}</p></div><StatusBadge s={match.canFulfill?'Available':'Partial'}/></div><p className="mt-2 text-sm">{match.availableUnits} compatible units · {match.canFulfill?'can fulfill':'cannot fully fulfill'} {match.requestedUnits} requested</p>{match.distanceKm>0&&<p className="text-xs text-navy/60">Approximately {match.distanceKm} km from hospital</p>}</li>)}</ul>}
</>}</div>};
if(!request)return <EmptyState title="No active request" body="Create a request to track its progress."/>;
if(closedMessage)return <div className="max-w-2xl"><h1 className="text-3xl font-semibold">Request status</h1>
  <p className="card mt-4" role="status">{request.id} · {closedMessage}</p></div>;
const L=(done:boolean,busy:boolean,t:string)=><li className="flex items-center gap-2 text-sm">{done?<Check size={16} className="text-green-700"/>:busy?<Loader2 size={16} className="animate-spin text-red"/>:<Circle size={16} className="text-navy/30"/>}{t}</li>,b=flow.bank,d=flow.donors;
return <div className="max-w-2xl"><h1 className="text-3xl font-semibold">Request status</h1><p className="mb-4 text-sm text-navy/60">{request.id} · {request.group} · {request.component} · {request.units} units · {request.urgency}</p>
<ul className="card mb-4 space-y-2">{L(true,false,'Request created')}{L(b!=='checking',b==='checking','Searching blood banks and checking inventory')}{L(d==='ready'||b==='accepted',d==='ranking','Finding and ranking eligible donors (only when needed)')}{L(b==='accepted',b==='pending'||d==='ready','Waiting for responses')}</ul>
<div className="grid gap-3 sm:grid-cols-2"><div className="card"><p className="font-medium">🩸 Blood bank availability</p><p className="text-sm text-navy/70">{{idle:'—',checking:'Checking inventory…',pending:'Stock available. Waiting for the blood bank to respond.',accepted:'Accepted. Units allocated.',rejected:'Rejected by blood bank.',insufficient:'Insufficient stock.'}[b]}</p></div>
<div className="card"><p className="font-medium">👤 Donor matching</p><p className="text-sm text-navy/70">{{idle:'Not needed unless the blood bank cannot supply.',ranking:'AI ranking donors…',ready:'Ranked donors are ready.'}[d]}</p>{d==='ready'&&<Link className="text-sm text-red" to="/app/donors">View AI recommended donors</Link>}</div></div></div>}
function MockRewardsAdmin(){const {policy,setPolicy,notify}=useStore(),[p,setP]=useState(policy);
return <div className="max-w-xl"><h1 className="mb-4 text-3xl font-semibold">Rewards &amp; benefit policy</h1><div className="card space-y-4">
{([['reward','Platform reward (₹)'],['validityMonths','Blood benefit validity (months)'],['cooldownDays','Donation cooldown (days)']] as const).map(([k,l])=><label key={k} className="block text-sm">{l}<input type="number" min={1} className="inp mt-1" value={p[k]} onChange={e=>setP({...p,[k]:+e.target.value})}/></label>)}
<button className="btn-p" onClick={()=>{setPolicy(p);notify('Policy saved','admin')}}>Save policy</button></div>
<p className="mt-3 text-xs text-navy/60">Final reward and benefit policies must comply with applicable laws, regulations and affiliated blood-bank policies. The cooldown interval follows the configured medical or blood-bank protocol.</p></div>}
export function RewardsAdmin(){return USE_MOCKS?<MockRewardsAdmin/>:<div className="max-w-xl"><h1 className="mb-4 text-3xl font-semibold">Rewards &amp; benefit policy</h1><div className="card"><p className="font-medium">Policy management is unavailable.</p><p className="mt-1 text-sm text-navy/60">Reward and benefit policies are not connected to a persisted administrator API. Changes are not saved in live mode.</p></div></div>}
import {DataTable} from '../components/DataTable';
export function BankResponses(){return <PersistedBankResponses/>}
function PersistedBankResponses(){
  const {request:currentRequest}=useStore();
  const [requests,setRequests]=useState<BloodRequest[]>([]),[requestCode,setRequestCode]=useState(''),[rows,setRows]=useState<HospitalBankAssignment[]>([]),[requestsLoading,setRequestsLoading]=useState(true),[assignmentsLoading,setAssignmentsLoading]=useState(false),[error,setError]=useState(''),[authRequired,setAuthRequired]=useState(false);
  useEffect(()=>{let active=true;const load=async()=>{if(!getAccessToken()){setAuthRequired(true);setRequestsLoading(false);return}setAuthRequired(false);setRequestsLoading(true);setError('');try{const result=await requestService.listMine();if(active)setRequests(result)}catch(e){if(active)setError(apiErrorMessage(e))}finally{if(active)setRequestsLoading(false)}};void load();return()=>{active=false}},[]);
  useEffect(()=>{if(!requests.length)return;setRequestCode(previous=>requests.some(item=>item.id===previous)?previous:requests.some(item=>item.id===currentRequest?.id)?currentRequest!.id:requests[0].id)},[requests,currentRequest?.id]);
  useEffect(()=>{if(!requestCode||authRequired)return;let active=true;setRows([]);setAssignmentsLoading(true);setError('');bloodBankRequestService.listForHospitalRequest(requestCode).then(result=>{if(active)setRows(result)}).catch(e=>{if(active)setError(apiErrorMessage(e))}).finally(()=>{if(active)setAssignmentsLoading(false)});return()=>{active=false}},[requestCode,authRequired]);
  const selected=requests.find(item=>item.id===requestCode);
  return <div className="max-w-3xl"><div className="mb-4 flex items-center justify-between"><h1 className="text-3xl font-semibold">Bank responses</h1><button className="btn-s" disabled={requestsLoading||assignmentsLoading||!requestCode} onClick={()=>{const code=requestCode;if(code){setAssignmentsLoading(true);setError('');bloodBankRequestService.listForHospitalRequest(code).then(setRows).catch(e=>setError(apiErrorMessage(e))).finally(()=>setAssignmentsLoading(false))}}}>Refresh</button></div>
    {authRequired&&<div className="card"><p className="font-medium">Sign in to view bank responses</p><Link className="mt-2 inline-block text-sm text-red" to="/login">Go to sign in</Link></div>}
    {error&&<p role="alert" className="mb-3 rounded-lg bg-red-50 p-3 text-sm text-red">{error}</p>}
    {requestsLoading?<div className="card" aria-busy="true"><LoadingSkeleton n={1}/><p className="text-sm text-navy/60">Loading your blood requests…</p></div>:!authRequired&&!error&&requests.length===0?<EmptyState title="No hospital requests yet" body="Create a blood request before viewing blood bank responses."/>:!authRequired&&requests.length>0&&<>
      <label className="mb-3 block text-sm font-medium">Blood request<select aria-label="Blood request" className="inp mt-1" value={requestCode} onChange={e=>setRequestCode(e.target.value)}>{requests.map(item=><option value={item.id} key={item.id}>{item.id} · {item.group} {item.component} · {item.units} units · {item.status??'CREATED'}</option>)}</select></label>
      {selected&&<p className="mb-3 text-sm text-navy/60">{selected.group} · {selected.component} · {selected.units} units · {selected.city}</p>}
      {assignmentsLoading?<div className="card" aria-busy="true"><LoadingSkeleton n={2}/><p className="mt-2 text-sm text-navy/60">Loading persisted bank assignments…</p></div>:!error&&rows.length===0?<EmptyState title="No bank assignments yet" body="No blood banks have been assigned to this request."/>:<div className="space-y-3">{rows.map(row=>{const state=assignmentStatusText(row.status);return <article className="card" key={row.assignmentId}><div className="flex flex-wrap items-start justify-between gap-2"><div><p className="font-medium">{row.bloodBankName}</p><p className="text-sm text-navy/60">{row.city}</p></div><span className="rounded-full bg-navy/5 px-3 py-1 text-sm font-medium">{state.label}</span></div><p className="mt-2 text-sm text-navy/70">{state.detail}</p><p className="mt-2 text-xs text-navy/50">Assigned {new Date(row.createdAt).toLocaleString()}{row.respondedAt?` · Responded ${new Date(row.respondedAt).toLocaleString()}`:''}{row.closedAt?` · Closed ${new Date(row.closedAt).toLocaleString()}`:''}</p></article>})}</div>}
    </>}
  </div>;
}
export function BankDonations(){return mockWorkflowEnabled(USE_MOCKS)?<MockBankDonations/>:<div className="max-w-3xl"><h1 className="mb-4 text-3xl font-semibold">Donor donations</h1><div className="card"><p className="font-medium">Donor donation history is unavailable in live mode.</p><p className="mt-1 text-sm text-navy/60">This view is not connected to a persisted backend API. No sample donation records are shown.</p></div></div>}
function MockBankDonations(){const {history}=useStore();const rows=[...history.map(h=>({donor:'D102',group:'O-',units:h.units,date:h.date,status:'Completed'})),{donor:'D421',group:'A+',units:1,date:'20 Oct 2026',status:'Completed'},{donor:'D211',group:'B+',units:1,date:'18 Oct 2026',status:'Completed'}];
return <div className="max-w-3xl"><h1 className="mb-4 text-3xl font-semibold">Donor donations</h1><div className="card"><DataTable rows={rows} cols={[{key:'donor',label:'Donor'},{key:'group',label:'Group'},{key:'units',label:'Units'},{key:'date',label:'Date'},{key:'status',label:'Status'}]}/></div></div>}
export function BankAllocations(){
  const [releases,setReleases]=useState<BloodBankReleaseHistory[]>([]),[loading,setLoading]=useState(true),[error,setError]=useState(''),[authRequired,setAuthRequired]=useState(false);
  const load=async()=>{
    setError('');
    if(USE_MOCKS){setReleases([]);setAuthRequired(false);setLoading(false);return}
    if(!getAccessToken()){setReleases([]);setAuthRequired(true);setLoading(false);return}
    setAuthRequired(false);setLoading(true);
    try{setReleases(await bloodBankRequestService.listReleaseHistoryForBank())}
    catch(e){setError(apiErrorMessage(e))}
    finally{setLoading(false)}
  };
  useEffect(()=>{void load()},[]);
  return <div className="max-w-3xl">
    <div className="mb-4 flex items-center justify-between"><h1 className="text-3xl font-semibold">Blood release history</h1><button className="btn-s" disabled={loading||USE_MOCKS} onClick={()=>void load()}>Refresh</button></div>
    {USE_MOCKS?<div className="card"><p className="font-medium">Live release history is unavailable in demo mode.</p><p className="text-sm text-navy/60">Connect to the backend to view persisted blood releases.</p></div>:authRequired?<div className="card"><p className="font-medium">Sign in to view blood release history</p><Link className="mt-2 inline-block text-sm text-red" to="/login">Go to sign in</Link></div>:<>
      {loading?<div className="card" aria-busy="true"><LoadingSkeleton n={2}/><p className="mt-2 text-sm text-navy/60">Loading persisted release history…</p></div>:null}
      {error&&<div className="mb-3 rounded-lg border border-red/20 bg-red-50 p-3"><p role="alert" className="text-sm text-red">{error}</p><button className="btn-s mt-2" disabled={loading} onClick={()=>void load()}>Try again</button></div>}
      {!loading&&!error&&releases.length===0&&<EmptyState title="No blood releases yet" body="Confirmed releases by this blood bank will appear here."/>}
      {!loading&&!error&&releases.length>0&&<div className="space-y-3">{releases.map(release=><article className="card" key={release.releaseId}>
        <div className="flex flex-wrap items-start justify-between gap-2"><div><p className="font-medium">{release.requestCode} · {release.hospitalName}</p><p className="text-sm text-navy/60">{release.city}</p></div><time className="text-xs text-navy/60" dateTime={release.releasedAt}>{new Date(release.releasedAt).toLocaleString()}</time></div>
        <dl className="mt-3 grid grid-cols-2 gap-3 text-sm sm:grid-cols-4"><div><dt className="text-navy/60">Blood group</dt><dd className="font-medium">{fromBackendBloodGroup(release.bloodGroup)}</dd></div><div><dt className="text-navy/60">Component</dt><dd className="font-medium">{fromBackendComponent(release.component)}</dd></div><div><dt className="text-navy/60">Total released</dt><dd className="font-medium">{release.releasedUnits} units</dd></div><div><dt className="text-navy/60">Release ID</dt><dd className="break-all font-mono text-xs">{release.releaseId}</dd></div></dl>
        {release.lines.length>0&&<div className="mt-4 border-t border-navy/10 pt-3"><h2 className="text-sm font-medium">Inventory batches released</h2><ul className="mt-2 space-y-1 text-sm text-navy/70">{release.lines.map((line,index)=><li className="flex flex-wrap justify-between gap-2" key={`${release.releaseId}-${line.inventoryBatchId}-${index}`}><span className="font-mono text-xs">Batch {line.inventoryBatchId}</span><span>{line.releasedUnits} units</span></li>)}</ul></div>}
      </article>)}</div>}
    </>}</div>;
}
export function PublicRequests(){return mockWorkflowEnabled(USE_MOCKS)?<MockPublicRequests/>:<div className="max-w-3xl"><h1 className="mb-4 text-3xl font-semibold">Public requests</h1><div className="card"><p className="font-medium">Public requests are unavailable in live mode.</p><p className="mt-1 text-sm text-navy/60">This workflow is not connected to the backend. Local mock requests and actions are disabled.</p></div></div>}
function MockPublicRequests(){const {publicReqs,resolvePublic}=useStore();return <div className="max-w-3xl"><h1 className="mb-4 text-3xl font-semibold">Public requests</h1>{!publicReqs.length?<EmptyState title="No public requests yet" body="Requests from patients and families using Find Blood appear here."/>:<ul className="space-y-3">{publicReqs.map(r=><li key={r.id} className="card"><div className="flex items-center justify-between"><p className="font-medium">{r.id} · {r.group} · {r.component} · {r.units} units</p><span className="text-xs text-navy/60">{r.status}</span></div><p className="text-sm text-navy/70">{r.name} · {r.phone} · {r.city} · for {r.centre}</p>
{r.status==='Open'&&<div className="mt-3 flex gap-2"><button className="btn-p" onClick={()=>resolvePublic(r.id,'Acknowledged')}>Acknowledge &amp; call back</button><button className="btn-s" onClick={()=>resolvePublic(r.id,'Declined')}>Can’t fulfil</button></div>}</li>)}</ul>}<p className="mt-3 text-xs text-navy/60">Verify the patient’s hospital documentation before issuing blood.</p></div>}
