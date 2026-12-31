import drop from '../assets/crimson-drop.svg';
import {HeartPulse,MapPin,BadgeCheck,ArrowRight} from 'lucide-react';
import {useState} from 'react';import {Link,useNavigate} from 'react-router-dom';import {motion} from 'framer-motion';import {Building2,Cpu,Users} from 'lucide-react';import {Count} from '../components/Count';import Sections from './Sections';import {Logo} from '../components/Logo';import {USE_MOCKS} from '../services/api';
const stats:[number,string,string,string][]=[[12420,'','+','Registered donors'],[3820,'','','Active donors'],[97,'','%','Successful matches'],[5,'< ',' min','Average matching time']];
export default function Landing(){const nv=useNavigate(),[q,setQ]=useState({group:'O-',component:'RBC',city:'Bhopal'});return <div className="landing">
<header className="mx-auto flex max-w-6xl flex-wrap items-center justify-between gap-3 px-4 py-4 sm:px-5"><Logo/><a href="#need-blood" className="hidden lg:block font-medium hover:text-red">Search by location</a><span className="flex flex-wrap items-center justify-end gap-2"><Link to="/find-blood" className="btn-p px-3 sm:px-4">Find blood</Link><Link to="/login" className="btn-s px-3 sm:px-4">Log in</Link>{USE_MOCKS&&<Link to="/app" className="btn-s px-3 sm:px-4">Open demo</Link>}</span></header>
<section className="hero">
  <div className="mx-auto grid max-w-6xl items-center px-5 md:grid-cols-2">
    <div>
      <p className="eyebrow flex items-center gap-2"><HeartPulse size={19}/> Blood donation network</p>
      <h1>One network.<br/>More chances<br/>to <span className="text-red">give life.</span></h1>
      <p className="max-w-lg text-lg text-navy/70">Connect with hospitals and blood banks near you. Find donation requests and manage your journey in one place.</p>
      <div className="mt-7 flex flex-wrap gap-3">
        <Link to="/register" className="btn-p">Become a donor <ArrowRight size={17}/></Link>
        <Link to="/find-blood" className="btn-s">Find blood</Link>
        <Link to="/blood-assistance" className="btn-s">Request blood assistance</Link>
      </div>
    </div>
    <figure aria-hidden="true">
      <img src={drop} alt="" width="640" height="520"/>
      <span><BadgeCheck/>Profile verification</span>
      <span><MapPin/>Nearby requests</span>
    </figure>
  </div>
</section>
<section className="mx-auto max-w-6xl px-5 py-7">
<div className="pipeline grid gap-3 md:grid-cols-3" aria-label="Matching pipeline">
{[[Building2,'Hospital','O− · RBC · 2 units'],[Cpu,'Donor matching','Compatibility, distance, availability'],[Users,'Nearby donors','Ranked by match score']].map(([I,t,s]:any,i)=><motion.div key={t} initial={{opacity:0,y:8}} animate={{opacity:1,y:0}} transition={{delay:i*.4}}>
<div className="flex items-center gap-3 rounded-lg border border-navy/10 p-3"><I className="text-red"/><div><p className="font-medium">{t}</p><p className="text-sm text-navy/60">{s}</p></div></div>{i<2&&<div className="mx-auto hidden h-6 w-px animate-pulse bg-red"/>}</motion.div>)}</div></section>
<section id="need-blood" className="mx-auto max-w-6xl px-5 pb-10"><form className="card" onSubmit={e=>{e.preventDefault();nv(`/find-blood?group=${encodeURIComponent(q.group)}&component=${q.component}&city=${encodeURIComponent(q.city)}`)}}><h2 className="text-2xl font-semibold">Need blood?</h2><p className="text-sm text-navy/60">For patients and their families. No account needed.</p>
<div className="mt-4 grid gap-3 md:grid-cols-4"><label className="text-sm">Blood group<select className="inp mt-1" value={q.group} onChange={e=>setQ({...q,group:e.target.value})}>{['O-','O+','A-','A+','B-','B+','AB-','AB+'].map(g=><option key={g}>{g}</option>)}</select></label><label className="text-sm">Component<select className="inp mt-1" value={q.component} onChange={e=>setQ({...q,component:e.target.value})}>{['RBC','Plasma','Platelets'].map(g=><option key={g}>{g}</option>)}</select></label><label className="text-sm">Location<input className="inp mt-1" value={q.city} onChange={e=>setQ({...q,city:e.target.value})}/></label><button className="btn-p self-end">Find blood</button></div></form></section>
{USE_MOCKS&&<section className="mx-auto max-w-6xl px-5 pb-16"><p className="mb-3 text-xs text-navy/50">Illustrative demo metrics — not live platform totals.</p><div className="grid grid-cols-2 gap-4 md:grid-cols-4">{stats.map(([n,pre,suf,l])=><div key={l} className="card"><p className="font-serif text-3xl"><Count to={n} pre={pre} suf={suf}/></p><p className="text-sm text-navy/60">{l}</p></div>)}</div></section>}
<Sections/><footer className="border-t border-navy/10 p-6 text-center text-xs text-navy/60"><p className="mb-2 font-serif text-base text-navy">RaktSetu AI — because when every drop matters, the right connection can make the difference.</p>RaktSetu AI provides operational donor-matching assistance and does not replace medical judgment, blood-bank verification, or clinical compatibility testing.</footer></div>}
