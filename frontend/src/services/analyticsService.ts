import {delay} from './api';
const g=['O+','O-','A+','A-','B+','B-','AB+','AB-'];
export const analyticsService={forecast:(days:number,extra=0)=>delay(g.map((b,i)=>({group:b,history:[48,22,40,10,26,9,12,6][i],forecast:Math.round([52,31,42,11,27,10,12,6][i]*days/7)+(b==='O-'?extra:0)})),200)};
export interface Filters{days:number;group:string;component:string;hospital:string;bank:string;urgency:string}
const rng=(s:string)=>{let h=7;for(const c of s)h=(Math.imul(h,31)+c.charCodeAt(0))|0;return()=>{h=(Math.imul(h,1664525)+1013904223)|0;return(h>>>0)/4294967296}};
// Deterministic sample series. Replace with GET /analytics/trends?... when the backend is connected.
export const trendService={trend:(f:Filters)=>{const r=rng(JSON.stringify(f)),k=(f.group==='All'?1:.35)*(f.component==='All'?1:.5)*(f.hospital==='All'?1:.6)*(f.bank==='All'?1:.6),u=f.urgency==='All'?1:f.urgency==='CRITICAL'?.25:f.urgency==='URGENT'?.4:.35;
return delay(Array.from({length:f.days},(_,i)=>{const demand=Math.round((40+r()*25)*k),supply=Math.round((38+r()*25)*k);return{day:`D${i+1-f.days||0}`.replace('D0','Today'),demand,supply,matches:Math.round((8+r()*8)*k),emergency:Math.round((6+r()*6)*k*u),matchMin:+(3+r()*3).toFixed(1),donations:Math.round((14+r()*10)*k),fulfil:Math.round(70+r()*25),response:Math.round(62+r()*30)}}),250)}};
