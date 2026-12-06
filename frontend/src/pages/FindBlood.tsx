import {useEffect,useState} from 'react';import {Link,useSearchParams} from 'react-router-dom';import {MapPin,Phone,Search,Siren} from 'lucide-react';import {Logo} from '../App';import {EmptyState,LoadingSkeleton,Modal} from '../components/ui';import {useStore} from '../store';import {USE_MOCKS} from '../services/api';import {inventoryService} from '../services/inventoryService';import {apiErrorMessage} from '../services/apiErrors';import {normalizeCityInput} from '../utils/adminDisplay';
const GROUPS=['O-','O+','A-','A+','B-','B+','AB-','AB+'],COMPS=['RBC','Plasma','Platelets'],CITIES=['Bhopal','Indore','Pune','Mumbai'];
const CENTRES=[['City Care Blood Bank',2.4,'+91 90000 00101'],['Lakeview Blood Centre',4.1,'+91 90000 00102'],['Central City Blood Bank',6.8,'+91 90000 00103'],['Sunrise Blood Centre',9.5,'+91 90000 00104']] as const;
const hash=(s:string)=>[...s].reduce((a,c)=>(a*31+c.charCodeAt(0))>>>0,7);
const tone=(u:number)=>u>=20?['Available','bg-green-50 text-green-700']:u>0?['Limited','bg-amber-50 text-amber-700']:['Not available','bg-red-50 text-red'];
interface Res{name:string;city?:string;km?:number;phone?:string;units:number;canFulfill?:boolean;bloodGroup?:string;expiryDate?:string}
export default function FindBlood(){const {addPublicReq,inventory}=useStore(),[sp]=useSearchParams(),[q,setQ]=useState({group:sp.get('group')||'O-',component:sp.get('component')||'RBC',city:sp.get('city')||'Bhopal',units:2}),[err,setErr]=useState(''),[loading,setL]=useState(false),[res,setRes]=useState<Res[]|null>(null),
[pick,setPick]=useState<string|null>(null),[f,setF]=useState({name:'',phone:'',units:2}),[fe,setFe]=useState<Record<string,string>>({}),[sent,setSent]=useState('');
const run=async(x=q)=>{const city=normalizeCityInput(x.city);if(!city)return setErr('Enter your city or area.');if(!(Number.isInteger(x.units)&&x.units>=1&&x.units<=10))return setErr('Units must be a whole number between 1 and 10.');const query={...x,city};setErr('');setL(true);setRes(null);try{if(!USE_MOCKS){const results=await inventoryService.available(query);setRes(results.map(item=>({name:item.name,city:item.city,km:item.distanceKm,units:item.availableUnits,canFulfill:item.canFulfill,bloodGroup:item.bloodGroup,expiryDate:item.nearestExpiryDate})));return}await new Promise(r=>setTimeout(r,700));const key={RBC:'rbc',Plasma:'plasma',Platelets:'platelets'}[x.component] as 'rbc'|'plasma'|'platelets';setRes(CENTRES.map(([name,km,phone])=>{let units=name==='City Care Blood Bank'?inventory[x.group]?.[key]??0:hash(name+x.group+x.component)%35;if(name!=='City Care Blood Bank'&&x.group.endsWith('-'))units=Math.floor(units*.4);return{name,city,km,phone,units}}).sort((a,b)=>a.km-b.km))}catch(error){setErr(apiErrorMessage(error))}finally{setL(false)}};
useEffect(()=>{if(sp.get('group'))run()},[]);
const open=(c:string)=>{setPick(c);setSent('');setFe({});setF({name:'',phone:'',units:q.units})},submit=()=>{const e:Record<string,string>={};if(f.name.trim().length<2)e.name='Enter your name.';if(!/^\+?[0-9 ]{10,15}$/.test(f.phone))e.phone='Enter a valid phone number.';if(!(f.units>=1&&f.units<=10))e.units='Units must be 1 to 10.';setFe(e);if(Object.keys(e).length)return;
addPublicReq({name:f.name,phone:f.phone,group:q.group,component:q.component,units:f.units,city:q.city,centre:pick!});setSent(pick!)},none=res&&res.every(r=>r.units<q.units);
return <div className="min-h-screen"><header className="mx-auto flex max-w-4xl items-center justify-between p-5"><Link to="/"><Logo/></Link><Link to="/login" className="btn-s">Log in</Link></header>
<main className="mx-auto max-w-4xl px-5 pb-16"><h1 className="text-3xl font-semibold md:text-4xl">Need blood?</h1><p className="mt-2 text-navy/70">Patients and their families can check nearby blood centres without creating an account.</p><Link to="/blood-assistance" className="btn-s mt-4">Request hospital assistance</Link>
<div className="card mt-5"><fieldset><legend className="mb-2 text-sm font-medium">Blood group</legend><div className="grid grid-cols-4 gap-2 sm:grid-cols-8">{GROUPS.map(g=><button key={g} type="button" aria-pressed={q.group===g} onClick={()=>setQ({...q,group:g})} className={`rounded-lg border py-2 text-sm font-medium ${q.group===g?'border-red bg-red-50 text-red':'border-navy/20'}`}>{g.replace('-','−')}</button>)}</div></fieldset>
<div className="mt-4 grid gap-3 sm:grid-cols-3"><label className="text-sm">Component<select className="inp mt-1" value={q.component} onChange={e=>setQ({...q,component:e.target.value})}>{COMPS.map(c=><option key={c}>{c}</option>)}</select></label>
<label className="text-sm">Location<input list="cities" className="inp mt-1" value={q.city} onChange={e=>setQ({...q,city:e.target.value})}/><datalist id="cities">{CITIES.map(c=><option key={c} value={c}/>)}</datalist></label>
<label className="text-sm">Units needed<input type="number" className="inp mt-1" value={q.units} onChange={e=>setQ({...q,units:+e.target.value})}/></label></div>
{err&&<p role="alert" className="mt-2 text-sm text-red">{err}</p>}<button className="btn-p mt-4" onClick={()=>run()} disabled={loading}><Search size={16}/>Find blood</button></div>
{loading&&<div className="mt-5 space-y-3"><LoadingSkeleton n={3}/></div>}
{res&&<>{res.length===0?<div className="mt-6"><EmptyState title="No matching inventory found" body="No verified blood bank currently has unexpired compatible stock in this city."/></div>:<><h2 className="mb-3 mt-6 text-xl">Matching blood bank inventory in {q.city}</h2><ul className="space-y-3">{res.map((c,index)=>{const [l,cl]=tone(c.units);return <li key={`${c.name}-${c.bloodGroup}-${index}`} className="card flex flex-wrap items-center justify-between gap-3"><div><p className="font-medium">{c.name}</p><p className="text-sm text-navy/60">{c.bloodGroup} {q.component} · {c.city??q.city}{c.expiryDate?` · nearest expiry ${c.expiryDate}`:''}</p></div><div className="text-right"><span className={`rounded-full px-2 py-0.5 text-xs font-medium ${c.canFulfill?'bg-green-50 text-green-700':cl}`}>{c.canFulfill?'Can fulfill request':l}</span><p className="mt-1 text-sm">{c.units} compatible units · need {q.units}</p></div></li>})}</ul></>}</>}
{!res&&!loading&&<div className="mt-6"><EmptyState title="Search to see nearby blood centres" body="Choose a blood group, component and location, then press Find blood."/></div>}
<p className="mt-8 text-xs text-navy/60">Stock shown is indicative and changes quickly, so always confirm with the blood centre. Blood is issued only by a licensed blood centre after medical verification and hospital documentation. RaktSetu AI does not sell blood. Other blood groups may be compatible; ask the blood centre or your doctor. In a medical emergency contact your hospital or local emergency services (112 in India).</p></main>
{USE_MOCKS&&<Modal open={!!pick} onClose={()=>setPick(null)} title={sent?'Request sent':'Request blood'}>{sent?<><p className="text-sm">Your request was sent to {sent}. They will contact you on {f.phone}.</p><p className="mt-2 text-xs text-navy/60">This does not reserve blood. Please confirm directly with the centre.</p><button className="btn-p mt-4" onClick={()=>setPick(null)}>Done</button></>
:<div className="space-y-3"><p className="text-sm text-navy/70">{q.units>0&&`${q.group.replace('-','−')} ${q.component} · ${q.city} · to ${pick}`}</p>
{([['name','Patient or relative name','text'],['phone','Phone number','tel']] as const).map(([k,l,t]) =>
  <label key={k} className="block text-sm">
    {l}
    <input
      type={t}
      className="inp mt-1"
      value={f[k]}
      onChange={e => setF({...f,[k]:e.target.value})}
            aria-invalid={!!fe[k]}
    />
    {fe[k] && <span role="alert" className="text-xs text-red">{fe[k]}</span>}
  </label>
)}

<label className="block text-sm">
  Units needed
  <input
    type="number"
    className="inp mt-1"
    value={f.units}
    onChange={e => setF({...f,units:+e.target.value})}
    onKeyDown={e => {
      if (e.key === 'Enter') {
        e.preventDefault();
        (e.currentTarget.closest('[role="dialog"]')?.querySelector('button.btn-p') as HTMLButtonElement)?.focus();
      }
    }}
  />
  {fe.units && <span role="alert" className="text-xs text-red">{fe.units}</span>}
</label><p className="text-xs text-navy/60">Your phone number is shared only with the blood centre handling your request.</p><div className="flex justify-end gap-2"><button className="btn-s" onClick={()=>setPick(null)}>Cancel</button><button className="btn-p" onClick={submit}>Send request</button></div></div>}</Modal>}</div>}
