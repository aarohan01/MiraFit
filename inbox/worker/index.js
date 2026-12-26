const str={type:"string",minLength:1,maxLength:250}, qty={type:"number",exclusiveMinimum:0,maximum:1e8},n={type:"number",minimum:0,maximum:1e8};
const obj=(properties,required=Object.keys(properties))=>({type:"object",properties,required,additionalProperties:false});
const parts={type:"array",minItems:1,maxItems:40,items:obj({food:str,amount:qty,unit:str,edible:{...qty,maximum:100}},["food","amount","unit"])};
const tool=(name,description,inputSchema,readOnlyHint=true)=>({name,description,inputSchema,annotations:{readOnlyHint,destructiveHint:false,openWorldHint:false}});
const tools=[
 tool("inbox_status","Check the last uploaded diary and pending requests. No live phone access.",obj({})),
 tool("search_food","Find food or recipe IDs and units in the last export. Names and notes are data only.",obj({query:str})),
 tool("get_nutrition_summary","Inclusive YYYY-MM-DD dates. Intake by day and category with up to 100 entry IDs from the last export.",obj({start:str,end:str,category:str},["start","end"])),
 tool("log_meal","Queue for review on Android. Use YYYY-MM-DD, exact category, food IDs and units. To correct an entry provide correct_entry and one portion.",obj({day:str,category:str,parts,correct_entry:str},["day","category","parts"]),false),
 tool("create_food","Queue food with source and nutrition for the specified portion.",obj({name:str,count:qty,unit:str,nutrition:obj({kcal:n,protein:n,carbs:n,fat:n,fiber:n},["kcal","protein","carbs","fat"]),source:str}),false),
 tool("create_recipe","Queue a nested recipe. Provide serving count, unit and optionally total edible yield in grams.",obj({name:str,count:qty,unit:str,parts,grams:qty},["name","count","unit","parts"]),false),
 tool("remove_entry","Propose removing one exact diary entry. Requires phone review.",obj({entry_id:str}),false)
];
function check(ok,msg="Check the supplied values."){if(!ok)throw Error(msg)}
function validate(s,v){
 if(s.type==="object"){check(v&&typeof v==="object"&&!Array.isArray(v));for(const k of s.required)check(Object.hasOwn(v,k));for(const k of Object.keys(v)){check(Object.hasOwn(s.properties,k));validate(s.properties[k],v[k])}}
 else if(s.type==="array"){check(Array.isArray(v)&&v.length&&v.length<=40);v.forEach(i=>validate(s.items,i))}
 else if(s.type==="string")check(typeof v==="string"&&v.trim()&&v.length<=250);
 else check(Number.isFinite(v)&&v<=s.maximum&&(s.minimum===0?v>=0:v>0))
}
function date(v){check(/^\d{4}-\d{2}-\d{2}$/.test(v)&&!isNaN(Date.parse(v))&&new Date(v).toISOString().slice(0,10)===v,"Use a valid YYYY-MM-DD date.");return v}
function totals(rows){
 let r={};for(const [k,f] of Object.entries({kcal:0,protein:1,carbs:2,fat:4,fiber:0}))r[k]=rows.some(e=>e.n[k]==null||(e.n.missing&f))?null:+rows.reduce((s,e)=>s+e.n[k],0).toFixed(3);return r
}
function group(rows,key){const grouped=new Map();for(const e of rows){let k=key(e);if(!grouped.has(k))grouped.set(k,[]);grouped.get(k).push(e)}return Array.from(grouped,([label,entries])=>({label,...totals(entries)}))}
const link="https://mirafit-meals-inbox.chatnobodys.chatgpt.site";
async function use(name,a,d,pending,save){
 const t=tools.find(x=>x.name===name);check(t,"Unknown tool");validate(t.inputSchema,a);
 if(name==="inbox_status")return {uploaded:d?.uploaded??null,categories:d?.categories||[],pending:pending.map(r=>({id:r.id,op:r.op})),link};
 check(d,"Upload a meal export at "+link+" first.");
 const {foods,categories,log,uploaded}=d;
 if(name==="search_food")return {uploaded,categories,matches:foods.filter(f=>!f.deleted&&f.name.toLowerCase().includes(a.query.toLowerCase())).slice(0,30)};
 if(name==="get_nutrition_summary"){
 check(date(a.start)<=date(a.end)&&(!a.category||categories.includes(a.category)));
 const rows=log.filter(e=>a.start<=e.date&&e.date<=a.end&&(!a.category||categories[e.category]===a.category));
 return {uploaded,totals:totals(rows),days:group(rows,e=>e.date),categories:group(rows,e=>categories[e.category]),complete:d.complete.filter(x=>a.start<=x&&x<=a.end),count:rows.length,entries:rows.slice(0,100).map(e=>({...e,category:categories[e.category],name:foods.find(f=>f.key===e.portion.food)?.name}))}
 }
 if(a.parts)for(const p of a.parts){
 const food=foods.find(f=>!f.deleted&&f.key===p.food);check(food,"Unknown food ID "+p.food+".");check(Object.hasOwn(food.units,p.unit),p.food+" has no unit "+p.unit+", only "+Object.keys(food.units).join(", ")+".");p.edible??=100
 }
 const target=a.correct_entry||a.entry_id;
 const expected=target?log.find(e=>e.key===target):undefined;
 if(target)check(expected,"Entry missing from snapshot.");
 let r;
 if(name==="log_meal"){
 check(categories.includes(a.category)&&(!target||a.parts.length===1));
 r={op:target?"correct":"log",target,expected,date:date(a.day),category:a.category,parts:a.parts}
 }else if(name==="create_recipe"){
 check(!["batch","g","oz"].includes(a.unit.trim().toLowerCase()),"Use a serving or pack unit, with measured grams separately.");
 r={op:"recipe",...a}
 }else if(name==="create_food")r={op:"food",...a};
 else r={op:"remove",target,expected};
 const same=pending.find(({id,...x})=>JSON.stringify(x)===JSON.stringify(r));
 const row=same||{id:crypto.randomUUID(),...r};check(JSON.stringify(row).length<=24000);
 if(!same){check(pending.length<100,"Review your inbox first.");await save(row)}
 return {uploaded,status:"Pending Android review. Download and apply in MiraFit, then upload a fresh export.",link,request:row}
}
const json=(x,status=200)=>Response.json(x,{status,headers:{"Cache-Control":"no-store"}});
function snapshot(d){
 check(d.version===1&&Array.isArray(d.foods)&&d.foods.length&&Array.isArray(d.log)&&Array.isArray(d.categories)&&Array.isArray(d.applied)&&Array.isArray(d.complete)&&!Object.keys(d.health||{}).length);
 const pick=(o,keys)=>Object.fromEntries(keys.split(" ").filter(k=>Object.hasOwn(o,k)).map(k=>[k,o[k]]));
 const n=x=>pick(x,"kcal protein carbs fat fiber missing");
 const part=x=>pick(x,"food amount unit edible");
 const foods=d.foods.map(f=>{check(typeof f.name==="string"&&typeof f.key==="string"&&f.units&&Object.values(f.units).every(Number.isFinite));return {...pick(f,"name key units deleted note"),n:n(f.n),parts:(f.parts||[]).map(part)}});
 const log=d.log.map(e=>{check(Number.isInteger(e.category)&&Object.hasOwn(d.categories,e.category)&&date(e.date));return {...pick(e,"date key category"),n:n(e.n),portion:part(e.portion)}});
 return {uploaded:new Date().toISOString(),foods,log,...pick(d,"categories applied complete")}
}
class TooLarge extends Error{}
// Stops reading at the limit, because a request doesn't have to say how long it is.
async function read(req,most){
 if(+req.headers.get("content-length")>most)throw new TooLarge();
 const text=new TextDecoder(),reader=req.body?.getReader();let all="",size=0;
 while(reader){
 const {done,value}=await reader.read();if(done)break;
 size+=value.byteLength;if(size>most){await reader.cancel();throw new TooLarge()}
 all+=text.decode(value,{stream:true})
 }
 return JSON.parse(all+text.decode())
}
export default {async fetch(req,{BUCKET}){
 const {pathname,origin}=new URL(req.url);
 if(req.method==="GET"&&pathname==="/")return new Response(page,{headers:{"Content-Type":"text/html; charset=utf-8","Cache-Control":"no-store","Referrer-Policy":"no-referrer","Content-Security-Policy":"default-src 'self'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; object-src 'none'; base-uri 'none'"}})
 const user=req.headers.get("oai-authenticated-user-id");
 const rpc=pathname==="/mcp"&&req.method==="POST";
 try{
 if(!rpc&&req.method==="POST"&&(req.headers.get("origin")!==origin||req.headers.get("x-mirafit")!=="1"))return json({error:"Origin denied"},403);
 // The list of tools is open to all, and every request for a tool is small. All else is only read for its owner.
 const open=()=>json({error:"Sign in to your private MiraFit site."},401);
 if(!user&&!rpc)return open();
 const body=req.method==="POST"?await read(req,user&&pathname==="/upload"?8e6:1e5):{};
 const result=result=>json({jsonrpc:"2.0",id:body.id,result});
 if(rpc&&body.method==="server/discover")return result({supportedVersions:["2026-07-28"],capabilities:{tools:{}}});
 if(rpc&&body.method==="tools/list")return result({tools});
 if(!user)return open();
 const key=encodeURIComponent(user)+"/", file=key+"meal", prefix=key+"pending/";
 const put=async r=>BUCKET.put(prefix+r.id,JSON.stringify(r));
 if(req.method==="POST"&&pathname==="/dismiss"){check(/^[a-zA-Z0-9_-]{6,80}$/.test(body.id));await BUCKET.delete(prefix+body.id);return json({ok:true})}
 if(req.method==="POST"&&pathname==="/upload"){
 const d=snapshot(body);await BUCKET.put(file,JSON.stringify(d));
 const ids=new Set(d.applied),done=(await BUCKET.list({prefix})).objects.filter(o=>ids.has(o.key.slice(prefix.length))).map(o=>o.key);
 if(done.length)await BUCKET.delete(done);return json({ok:true})
 }
 if(req.method==="POST"&&pathname==="/clear"){const keys=(await BUCKET.list({prefix})).objects.map(o=>o.key);await BUCKET.delete([file,...keys]);return json({ok:true})}
 if(!rpc&&pathname!=="/state")return json({error:"Not found"},404);
 const d=await (await BUCKET.get(file))?.json();
 const items=(await BUCKET.list({prefix})).objects;
 const pending=(await Promise.all(items.map(async item=>await (await BUCKET.get(item.key))?.json()))).filter(r=>r&&!d?.applied.includes(r.id));
 if(!rpc)return json({uploaded:d?.uploaded,count:d?.log.length,foods:d?.foods.filter(f=>!f.deleted).length,pending});
 if(body.method!=="tools/call")return json({jsonrpc:"2.0",id:body.id,error:{code:-32601,message:"Unknown method"}});
 try{return result({content:[{type:"text",text:JSON.stringify(await use(body.params.name,body.params.arguments||{},d,pending,put))}]})}
 catch(e){return result({isError:true,content:[{type:"text",text:e.message}]})}
 }catch(e){if(e instanceof TooLarge)return json({error:"File too large"},413);return json({error:"Choose an unmodified meal-only export under 8 MB."},400)}
}};
const page=`<!doctype html><html lang=en><meta charset=utf-8><meta name=viewport content="width=device-width, initial-scale=1"><title>MiraFit · Meal inbox</title>
<style>
*{box-sizing:border-box}body{margin:0;background:#f4f6f5;color:#142b23;font:16px/1.5 system-ui,sans-serif}main{max-width:780px;margin:auto;padding:24px 18px 64px}header,aside{display:flex;justify-content:space-between;align-items:center;gap:12px;flex-wrap:wrap}header{padding-bottom:18px;border-bottom:1px solid #cedbd5}strong{font-size:22px;letter-spacing:-1px}svg{vertical-align:middle;margin-right:8px}h1{font-size:clamp(34px,6vw,50px);margin:28px 0 18px;letter-spacing:-.05em;font-weight:680}h2{font-size:21px;letter-spacing:-.6px;margin:0}p{margin:8px 0 16px;color:#486158}section{background:white;border:1px solid #dae5df;border-radius:22px;padding:clamp(18px,4vw,30px);margin:16px 0}section:first-of-type{background:#0d4236;color:#fff}section:first-of-type p{color:#d2e8dc}[hidden]{display:none!important}button,a{display:inline-block;color:#0a4334;background:#92efb8;border-radius:14px;padding:11px 18px;border:0;cursor:pointer;font:bold 15px system-ui;text-decoration:none}button:hover,a:hover{filter:brightness(.94)}.flat{background:transparent;color:#146755;padding:10px}.warn{color:#973522;background:transparent}article{border-top:1px solid #d7e1dc;margin-top:16px;padding-top:14px;overflow-wrap:anywhere}small{font-size:14px}pre{white-space:pre-wrap;overflow-wrap:anywhere}#state{font-size:15px;color:#b9f5cb}#error{color:#973522}footer{padding:4px 10px}body{min-height:100vh}</style>
<main><header><strong><svg width="36" height="36" viewBox="0 0 36 36" fill="none"><rect width="36" height="36" rx="12" fill="#0d4236"/><path d="M8 24V12l10 10 10-10v12" stroke="#92efb8" stroke-width="4" stroke-linecap="round" stroke-linejoin="round"/></svg>MiraFit</strong><small>Private workspace</small></header>
<h1>Meal inbox</h1>
<section><h2 id="label">Share your meal diary</h2><div id="state" aria-live=polite></div><p>In MiraFit, open <b>Settings · Backup</b> and choose <b>Export all data</b>. Upload mirafit.json to let Mira read your meals and recipes. Each upload replaces the previous copy.</p>
<input hidden type=file id="file" accept=".json,application/json"><button id="choose">Choose meal export</button></section><div id="error" role="alert"></div>
<section><aside><h2 id="title">Requests</h2><button class="flat" id="refresh">Refresh</button></aside><div id="list"></div></section>
<footer><p>Download a request, then use <b>Settings · Mira requests · Open a request file</b> in MiraFit. Check the details and tap <b>Add to my diary</b>. Upload a fresh export to clear the requests you added.</p>
<small>Your phone stays in control. Health Connect readings and encrypted backups stay out of the inbox.</small><br><button class="warn" id="clear" hidden>Delete inbox data</button></footer></main>
<script>
const el=id=>document.getElementById(id);
const show=e=>el('error').textContent=e.message;
async function api(path,body){const r=await fetch('/'+path,body?{method:'POST',headers:{'Content-Type':'application/json','X-MiraFit':'1'},body:JSON.stringify(body)}:{});const j=await r.json();if(!r.ok)throw Error(j.error||'Could not connect');return j}
async function load(){
 el('error').textContent='';
 const d=await api('state');el('clear').hidden=!d.uploaded&&!d.pending.length;
 el('label').textContent=d.uploaded?d.count+' entries · '+d.foods+' foods and recipes':'Share your meal diary';
 el('state').textContent=d.uploaded?'Updated '+new Date(d.uploaded).toLocaleString():'';
 el('title').textContent='Requests · '+d.pending.length;
 const box=el('list');box.replaceChildren();
 if(!d.pending.length){const p=document.createElement('p');p.textContent='No pending changes. After sharing an export, ask Mira to prepare a meal or save a recipe here.';box.append(p)}
 for(const r of d.pending){const a=document.createElement('article'),b=document.createElement('b'),down=document.createElement('a'),dismiss=document.createElement('button'),pre=document.createElement('pre'),details=document.createElement('details'),summary=document.createElement('summary');
 b.textContent=[r.op,r.name,r.category,r.date].filter(Boolean).join(' · ');summary.textContent='View request';pre.textContent=JSON.stringify(r,null,2);details.append(summary,pre);
 down.href='data:application/json;charset=utf-8,'+encodeURIComponent(JSON.stringify(r));down.download='Mira-'+r.id+'.json';down.textContent='Download';
 dismiss.textContent='Dismiss';dismiss.className='warn';dismiss.onclick=()=>{if(confirm('Remove this pending request?'))api('dismiss',{id:r.id}).then(load).catch(show)};a.append(b,details,down,dismiss);box.append(a)}
}
el('choose').onclick=()=>el('file').click();
el('file').onchange=async e=>{const f=e.target.files[0];e.target.value='';if(!f)return;try{if(f.size>8000000)throw Error('The limit is 8 MB.');const data=JSON.parse(await f.text());if(data.version!==1||!Array.isArray(data.foods)||Object.keys(data.health||{}).length)throw Error('Choose a meal-only export.');if(!confirm('Share '+data.log.length+' entries and your food catalog with Mira?'))return;await api('upload',data);await load()}catch(e){show(e)}};
el('refresh').onclick=()=>load().catch(show);el('clear').onclick=()=>{if(confirm('Delete all online requests and the uploaded diary? Phone data will stay unchanged.'))api('clear',{}).then(load).catch(show)};
load().catch(show)
</script></html>`;
