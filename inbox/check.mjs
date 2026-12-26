import worker from './worker/index.js'
import assert from 'node:assert/strict'
const storage=new Map()
const BUCKET={get:k=>storage.has(k)?{json:()=>JSON.parse(storage.get(k))}:null,put:(k,v)=>storage.set(k,v),delete:k=>[k].flat().forEach(key=>storage.delete(key)),list:({prefix})=>({objects:[...storage.keys()].filter(k=>k.startsWith(prefix)).map(key=>({key}))})}
const origin="https://inbox.test"
async function get(path,body,user="a",check=true){const headers={origin,"oai-authenticated-user-id":user};if(check)headers['x-mirafit']='1';const response=await worker.fetch(new Request(origin+path,{headers,method:body?'POST':'GET',body:JSON.stringify(body)}),{BUCKET});return path==='/'?response.text():response.json()}
new Function((await get('/')).split('<script>')[1].split('</script>')[0])
const rpc=async(method,params)=> (await get('/mcp',{jsonrpc:'2.0',id:1,method,params})).result
assert.equal((await rpc('tools/list')).tools.length,7)
assert.ok((await rpc('server/discover')).capabilities.tools)
const call=async(name,args={})=>{const r=await rpc('tools/call',{name,arguments:args});return r.isError?false:JSON.parse(r.content[0].text)}
assert.equal((await call('inbox_status')).uploaded,null)
const date='2026-12-18',category='Breakfast',n={kcal:80,protein:4,fat:2,carbs:12},p={food:'milk',amount:100,unit:'ml',edible:100};
const diary={version:1,applied:[],complete:[],categories:[category],foods:[{key:'milk',name:'Milk',units:{ml:100},n}],log:[{key:'e',portion:p,category:0,date,n}]}
assert.ok((await get('/upload',diary,'a',false)).error)
assert.ok((await get('/upload',{...diary,health:{kg:88}})).error)
assert.ok((await get('/upload',diary)).ok);assert.ok((await get('/state',undefined,'')).error)
assert.equal((await call('search_food',{query:'milk'})).matches.length,1)
assert.equal((await call('get_nutrition_summary',{start:date,end:date})).totals.kcal,80)
const req={day:date,category,parts:[p]}
assert.equal(await call('log_meal',{...req,day:'2026-02-30'}),false)
assert.equal(await call('log_meal',{...req,parts:[{...p,amount:0}]}),false)
const log=await call('log_meal',req);assert.equal((await call('log_meal',req)).request.id,log.request.id)
assert.equal((await call('log_meal',{...req,correct_entry:'e'})).request.expected.key,'e')
assert.equal((await call('remove_entry',{entry_id:'e'})).request.expected.key,'e')
assert.ok(await call('create_food',{name:'Yogurt',unit:'g',count:100,nutrition:n,source:'label'}))
assert.ok(await call('create_recipe',{name:'Drink',unit:'glass',count:1,parts:[p]}))
for(const unit of ['oz','g','batch'])assert.equal(await call('create_recipe',{name:'Drink',unit,count:1,parts:[p]}),false)
assert.equal((await get('/state',undefined,'b')).pending.length,0)
// Nothing is read for someone who isn't signed in, or beyond the limit, whether or not the size is announced.
async function send(path,size,user){
 let sent=0;const body=new ReadableStream({pull(c){if(sent>=size)return c.close();sent+=65536;c.enqueue(new Uint8Array(65536).fill(32))}},{highWaterMark:0})
 const headers={origin,'x-mirafit':'1',...user&&{'oai-authenticated-user-id':user}}
 const {status}=await worker.fetch(new Request(origin+path,{method:'POST',headers,body,duplex:'half'}),{BUCKET});return {status,sent}
}
assert.deepEqual(await send('/upload',2e7),{status:401,sent:0})
const big=await send('/upload',2e7,'a');assert.equal(big.status,413);assert.ok(big.sent<8.2e6)
const tool=await send('/mcp',2e7);assert.equal(tool.status,413);assert.ok(tool.sent<3e5)
for(const category of ['length','constructor',-1,1,0.5])assert.ok((await get('/upload',{...diary,log:[{...diary.log[0],category}]})).error)

assert.equal((await get('/state')).pending.length,5)
await get('/upload',{...diary,applied:[log.request.id]});assert.equal((await get('/state')).pending.length,4)
await get('/clear',{});assert.equal(storage.size,0)
console.log("Passed discovery, all 7 MCP tools, privacy, sizes, categories, units, request replay, invalid portions and dates, user isolation, acknowledgments and deletion.")
