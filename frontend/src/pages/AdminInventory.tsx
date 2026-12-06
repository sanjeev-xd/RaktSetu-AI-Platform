import {useCallback,useEffect,useState} from 'react';
import axios from 'axios';
import {EmptyState,LoadingSkeleton} from '../components/ui';
import {USE_MOCKS} from '../services/api';
import {adminService,type AdminInventoryItem,type AdminPage} from '../services/adminService';
import {apiErrorMessage} from '../services/apiErrors';

const PAGE_SIZE=20;
const emptyPage:AdminPage<AdminInventoryItem>={content:[],page:0,size:PAGE_SIZE,totalElements:0,totalPages:0};

function errorMessage(error:unknown):string{
  if(axios.isAxiosError(error)&&error.response?.status===403)return 'Admin access is required to view platform inventory.';
  return apiErrorMessage(error);
}

function dateTime(value:string):string{
  const parsed=new Date(value);
  return Number.isNaN(parsed.getTime())?value:parsed.toLocaleString();
}

export default function AdminInventory(){
  const [result,setResult]=useState(emptyPage),[page,setPage]=useState(0),[loading,setLoading]=useState(!USE_MOCKS),[error,setError]=useState('');
  const load=useCallback(async(requestedPage:number)=>{
    setLoading(true);setError('');
    try{
      const response=await adminService.inventory({page:requestedPage,size:PAGE_SIZE});
      setResult(response);
      if(response.page!==requestedPage)setPage(response.page);
    }catch(cause){setResult({...emptyPage,page:requestedPage});setError(errorMessage(cause))}
    finally{setLoading(false)}
  },[]);
  useEffect(()=>{if(!USE_MOCKS)void load(page)},[load,page]);

  if(USE_MOCKS)return <div className="max-w-5xl"><h1 className="mb-4 text-3xl font-semibold">Blood bank inventory</h1><p role="status" className="rounded-lg border border-navy/10 bg-white p-4 text-sm text-navy/70">Admin inventory is available only when connected to the live backend. No demo inventory is shown.</p></div>;

  const pageCount=Math.max(result.totalPages,1);
  return <div className="max-w-6xl">
    <div className="mb-4 flex flex-wrap items-center justify-between gap-3"><div><h1 className="text-3xl font-semibold">Blood bank inventory</h1><p className="mt-1 text-sm text-navy/60">Read-only inventory from verified blood banks.</p></div><button type="button" className="btn-s" disabled={loading} onClick={()=>void load(page)}>{loading?'Refreshing…':'Refresh'}</button></div>
    {error&&<div role="alert" className="mb-4 rounded-lg bg-red-50 p-3 text-sm text-red"><p>{error}</p><button type="button" className="mt-2 underline" disabled={loading} onClick={()=>void load(page)}>Retry</button></div>}
    {loading?<div className="space-y-3" aria-busy="true"><LoadingSkeleton n={3}/><p className="text-sm text-navy/60">Loading inventory…</p></div>:result.content.length===0?<EmptyState title="No inventory records" body="No inventory records were returned for verified blood banks."/>:<div className="card overflow-x-auto"><table className="w-full min-w-[900px] text-left text-sm"><thead><tr className="border-b border-navy/10"><th className="p-2">Blood bank</th><th>City</th><th>Blood group</th><th>Component</th><th>Available units</th><th>Expiry date</th><th>Created</th><th>Updated</th></tr></thead><tbody>{result.content.map(item=>{const expired=new Date(`${item.expiryDate}T00:00:00`).getTime()<new Date(new Date().toDateString()).getTime();return <tr key={item.id} className="border-b border-navy/5"><td className="p-2 font-medium">{item.bloodBankName}</td><td>{item.city}</td><td>{item.bloodGroup}</td><td>{item.component}</td><td>{item.availableUnits}{item.availableUnits===0&&<span className="ml-2 rounded-full bg-navy/5 px-2 py-1 text-xs text-navy/60">Zero</span>}</td><td>{item.expiryDate}{expired&&<span className="ml-2 rounded-full bg-red-50 px-2 py-1 text-xs text-red">Expired</span>}</td><td>{dateTime(item.createdAt)}</td><td>{dateTime(item.updatedAt)}</td></tr>})}</tbody></table></div>}
    <div className="mt-4 flex items-center justify-end gap-3"><button type="button" className="btn-s" disabled={page<=0||loading||result.totalPages===0} onClick={()=>setPage(current=>current-1)}>Previous</button><span className="text-sm">Page {page+1} of {pageCount} · {result.totalElements} records</span><button type="button" className="btn-s" disabled={loading||result.totalPages===0||page+1>=result.totalPages} onClick={()=>setPage(current=>current+1)}>Next</button></div>
  </div>;
}
