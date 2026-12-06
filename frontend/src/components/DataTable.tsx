import {useMemo,useState} from 'react';import {ArrowDownUp,Inbox} from 'lucide-react';
export interface Col<T>{key:keyof T&string;label:string}
export function DataTable<T extends Record<string,any>>({rows,cols,pageSize=5,filterKey}:{rows:T[];cols:Col<T>[];pageSize?:number;filterKey?:keyof T&string}){
const [q,setQ]=useState(''),[sort,setSort]=useState<{k:string;d:1|-1}|null>(null),[pg,setPg]=useState(0),[f,setF]=useState('All');
const opts=filterKey?['All',...Array.from(new Set(rows.map(r=>String(r[filterKey]))))]:[];
const data=useMemo(()=>{let r=rows.filter(x=>(f==='All'||String(x[filterKey!])===f)&&JSON.stringify(Object.values(x)).toLowerCase().includes(q.toLowerCase()));if(sort)r=[...r].sort((a,b)=>(a[sort.k]>b[sort.k]?1:-1)*sort.d);return r},[rows,q,sort,f,filterKey]);
const pages=Math.max(1,Math.ceil(data.length/pageSize)),cur=Math.min(pg,pages-1),view=data.slice(cur*pageSize,cur*pageSize+pageSize);
return <div><div className="mb-3 flex gap-2"><input aria-label="Search table" placeholder="Search" className="inp max-w-xs" value={q} onChange={e=>{setQ(e.target.value);setPg(0)}}/>{filterKey&&<select aria-label="Filter" className="inp max-w-[10rem]" value={f} onChange={e=>{setF(e.target.value);setPg(0)}}>{opts.map(o=><option key={o}>{o}</option>)}</select>}</div>
<div className="overflow-x-auto"><table className="w-full text-left text-sm"><thead><tr className="border-b border-navy/10">{cols.map(c=><th key={c.key} className="p-2 font-medium" aria-sort={sort?.k===c.key?(sort.d===1?'ascending':'descending'):'none'}><button className="flex items-center gap-1" onClick={()=>setSort({k:c.key,d:sort?.k===c.key&&sort.d===1?-1:1})}>{c.label}<ArrowDownUp size={12}/></button></th>)}</tr></thead>
<tbody>{view.map((r,i)=><tr key={i} className="border-b border-navy/5">{cols.map(c=><td key={c.key} className="p-2">{String(r[c.key])}</td>)}</tr>)}</tbody></table></div>
{view.length===0&&<p className="flex items-center gap-2 p-4 text-sm text-navy/60"><Inbox size={16}/>No results match your filters.</p>}
<div className="mt-3 flex items-center justify-between text-sm"><span>{data.length} rows</span><span className="flex items-center gap-2"><button className="btn-s py-1" disabled={cur===0} onClick={()=>setPg(cur-1)}>Prev</button>{cur+1}/{pages}<button className="btn-s py-1" disabled={cur>=pages-1} onClick={()=>setPg(cur+1)}>Next</button></span></div></div>}
