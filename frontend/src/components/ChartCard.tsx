import {ResponsiveContainer} from 'recharts';

export const ChartCard=({t,children}:{t:string;children:any})=><div className="card" style={{height:280}}><p className="mb-2 text-sm font-medium">{t}</p><ResponsiveContainer width="100%" height="90%">{children}</ResponsiveContainer></div>;
