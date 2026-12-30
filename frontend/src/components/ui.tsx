import {Activity,Boxes,Droplets,Building2,Users,ClipboardList} from 'lucide-react';
import {ReactNode,useEffect,useRef} from 'react';import {AlertTriangle,Inbox,X} from 'lucide-react';
export function Modal({open,onClose,title,children}:{
  open:boolean; onClose:()=>void; title:string; children:ReactNode;
}){
  const dialog=useRef<HTMLDivElement>(null);
  const close=useRef(onClose);
  useEffect(()=>{close.current=onClose;},[onClose]);
  useEffect(()=>{
    if(!open)return;
    const panel=dialog.current;
    if(!panel)return;
    const previous=document.activeElement instanceof HTMLElement ? document.activeElement : null;
    const handleKey=(event:KeyboardEvent)=>{
      if(event.key==='Escape'){
        event.preventDefault();
        close.current();
        return;
      }
      if(event.key!=='Tab')return;
      const controls=Array.from(panel.querySelectorAll<HTMLElement>(
        'button, a[href], input:not([type="hidden"]), select, textarea, [tabindex]'
      )).filter(control=>control.tabIndex>=0&&!control.matches(':disabled')&&!control.closest('[hidden], [inert]'));
      const first=controls[0], last=controls[controls.length-1];
      if(!first||!last){
        event.preventDefault();
        return;
      }
      const active=document.activeElement;
      if(active===panel||!panel.contains(active)||(event.shiftKey?active===first:active===last)){
        event.preventDefault();
        (event.shiftKey?last:first).focus();
      }
    };
    panel.focus();
    document.addEventListener('keydown',handleKey);
    return ()=>{
      document.removeEventListener('keydown',handleKey);
      if(previous?.isConnected)previous.focus();
    };
  },[open]);
  if(!open)return null;
  return <div className="fixed inset-0 z-50 grid place-items-center overflow-y-auto bg-navy/50 p-4" onClick={onClose}>
    <div ref={dialog} tabIndex={-1} role="dialog" aria-modal="true" aria-label={title}
      onClick={event=>event.stopPropagation()}
      className="max-h-[calc(100dvh-2rem)] w-full min-w-0 max-w-md overflow-y-auto rounded-xl bg-white p-4 shadow-xl outline-none sm:p-6">
      <div className="mb-3 flex items-start justify-between gap-2">
        <h2 className="min-w-0 break-words text-xl font-semibold">{title}</h2>
        <button type="button" aria-label="Close" className="grid h-11 w-11 shrink-0 place-items-center rounded-lg"
          onClick={onClose}><X aria-hidden="true" size={18}/></button>
      </div>
      {children}
    </div>
  </div>;
}
export function ConfirmationModal({open,title,body,confirmLabel,danger,onConfirm,onClose}:{open:boolean;title:string;body:string;confirmLabel:string;danger?:boolean;onConfirm:()=>void;onClose:()=>void}){
return <Modal open={open} onClose={onClose} title={title}>{danger&&<p className="mb-2 flex items-center gap-2 text-sm font-medium text-red"><AlertTriangle size={16}/>This is a critical action</p>}<p className="text-sm text-navy/70">{body}</p><div className="mt-5 flex justify-end gap-2"><button className="btn-s" onClick={onClose}>Cancel</button><button className="btn-p" onClick={()=>{onConfirm();onClose()}}>{confirmLabel}</button></div></Modal>}
const tone:Record<string,string>={CRITICAL:'bg-red-50 text-red',URGENT:'bg-amber-50 text-amber-700',NORMAL:'bg-blue-50 text-blue-700',HIGH:'bg-red-50 text-red',MEDIUM:'bg-amber-50 text-amber-700',LOW:'bg-green-50 text-green-700',Fulfilled:'bg-green-50 text-green-700',Matched:'bg-blue-50 text-blue-700',Open:'bg-amber-50 text-amber-700'};
export const StatusBadge=({s}:{s:string})=><span className={`rounded-full px-2 py-0.5 text-xs font-medium ${tone[s]||'bg-navy/5'}`}>{s}</span>;
export const EmptyState=({title,body}:{title:string;body:string})=><div className="card max-w-md text-center"><Inbox className="mx-auto mb-2 text-navy/40"/><p className="font-medium">{title}</p><p className="text-sm text-navy/60">{body}</p></div>;
export const ErrorState=({body,retry}:{body:string;retry:()=>void})=><div role="alert" className="card max-w-md border-red/30"><p className="font-medium text-red">Something went wrong</p><p className="text-sm text-navy/70">{body}</p><button className="btn-s mt-3" onClick={retry}>Try again</button></div>;
export const Toast=({text}:{text:string})=><div role="status" aria-live="polite" className="fixed bottom-20 left-1/2 z-50 -translate-x-1/2 md:bottom-6">{text&&<div className="rounded-lg bg-navy px-4 py-2 text-sm text-white shadow-lg">{text}</div>}</div>;
export const LoadingSkeleton=({n=3}:{n?:number})=><>{Array.from({length:n},(_,i)=><div key={i} className="card h-28 animate-pulse"/>)}</>;
export function StatCard({l,v,tone}:{l:string;v:string|number;tone?:string}) {
  const Icon = /inventory|stock/i.test(l) ? Boxes : /donor/i.test(l) ? Users :
    /hospital|bank/i.test(l) ? Building2 : /request/i.test(l) ? ClipboardList :
    /donation/i.test(l) ? Droplets : Activity;
  return <div className="card metric">
    <Icon size={20} aria-hidden/>
    <div><p className="text-sm text-navy/70">{l}</p><p className={'text-2xl font-semibold '+(tone||'')}>{v}</p></div>
  </div>;
}
export const DatePicker=({value,onChange,label}:{value:string;onChange:(v:string)=>void;label:string})=><input type="date" aria-label={label} className="inp mt-1" max={new Date().toISOString().slice(0,10)} value={value} onChange={e=>onChange(e.target.value)}/>;
import {useState as useS,useEffect as useE} from 'react';
export const useDelay=(ms=500)=>{const [r,setR]=useS(false);useE(()=>{const t=setTimeout(()=>setR(true),ms);return()=>clearTimeout(t)},[]);return r};
