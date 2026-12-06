export function adminQuery(params:Record<string,unknown>):Record<string,string|number>{
  const out:Record<string,string|number>={};
  for(const [key,value] of Object.entries(params)){
    if(value===undefined||value===null||value==='')continue;
    if(typeof value==='string')out[key]=value.trim();
    else if(typeof value==='number')out[key]=value;
    else if(typeof value==='boolean')out[key]=String(value);
  }
  return out;
}
