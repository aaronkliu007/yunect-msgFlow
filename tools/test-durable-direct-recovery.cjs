const {test}=require('node:test');
const assert=require('node:assert/strict');
const {createDurableDirectRecovery}=require('../msgflow-app/src/main/resources/static/assets/durable-direct-recovery.js');
function storage(){const data=new Map();return {get length(){return data.size},key:i=>[...data.keys()][i]??null,getItem:k=>data.has(k)?data.get(k):null,setItem:(k,v)=>data.set(k,String(v)),removeItem:k=>data.delete(k),dump:()=>[...data.entries()]};}
const item={tenant:'dev-team',project:'project',workItemId:'7c85226c-e30c-4e58-98b2-990810b084e5',source:{conversation:'room',messageIds:['m1','m2'],content:'private text'},key:'secret-key',secret:'grant-secret'};
const actor={issuer:'https://msgflow.local',tenantId:'team',subjectId:'alice'};
test('survives a new tab while isolating account, tenant, issuer and target product',()=>{
 const persistent=storage(),session=storage();let current={...actor},target='https://devflow.example';
 const make=tab=>createDurableDirectRecovery({persistent,session:tab,current:()=>current,origin:()=>target});
 const first=make(session);assert.equal(first.record(item),true);assert.equal(first.lastMode(),'durable');const second=make(storage());assert.equal(second.list().length,1);assert.deepEqual(second.list()[0].source,{conversation:'room',messageIds:['m1','m2']});
 const raw=JSON.stringify(persistent.dump());assert.ok(!raw.includes('private text')&&!raw.includes('secret-key')&&!raw.includes('grant-secret'));
 for(const other of [{...actor,subjectId:'bob'},{...actor,tenantId:'other'},{...actor,issuer:'https://another.example'}]){current=other;assert.deepEqual(second.list(),[]);}current={...actor};target='https://different.example';assert.deepEqual(second.list(),[]);target='https://devflow.example';
 second.forget(second.list()[0]);assert.deepEqual(first.list(),[]);
});
test('independent records from multiple tabs do not overwrite each other',()=>{
 const persistent=storage(),make=()=>createDurableDirectRecovery({persistent,session:storage(),current:()=>actor,origin:()=> 'https://devflow.example'});const a=make(),b=make();
 assert.equal(a.record(item),true);assert.equal(b.record({...item,workItemId:'8c85226c-e30c-4e58-98b2-990810b084e5'}),true);assert.equal(a.list().length,2);a.forget(a.list().find(x=>x.workItemId===item.workItemId));assert.equal(b.list().length,1);
});
test('shows every recoverable record if concurrent tabs exceed the normal limit',()=>{
 const persistent=storage(),make=s=>createDurableDirectRecovery({persistent:s,session:storage(),current:()=>actor,origin:()=> 'https://devflow.example'});
 for(let i=0;i<21;i++){const temp=storage(),flow=make(temp),id=`${i.toString(16).padStart(8,'0')}-0000-4000-8000-000000000000`;assert.equal(flow.record({...item,workItemId:id}),true);for(const [key,value] of temp.dump())persistent.setItem(key,value);}
 const flow=make(persistent);assert.equal(flow.list().length,21);assert.equal(flow.record({...item,workItemId:'ffffffff-0000-4000-8000-000000000000'}),false);
});
test('falls back to the current tab if persistent storage is unavailable and refuses unverified identity',()=>{
 const blocked={get length(){throw Error('blocked')},key(){throw Error('blocked')},getItem(){throw Error('blocked')},setItem(){throw Error('blocked')},removeItem(){throw Error('blocked')}};const session=storage();let current={...actor};
 const first=createDurableDirectRecovery({persistent:blocked,session,current:()=>current,origin:()=> 'https://devflow.example'});assert.equal(first.record(item),true);assert.equal(first.lastMode(),'session');assert.equal(first.list().length,1);
 const other=createDurableDirectRecovery({persistent:blocked,session:storage(),current:()=>current,origin:()=> 'https://devflow.example'});assert.deepEqual(other.list(),[]);
 current={subjectId:'alice',tenantId:'team'};const noIssuer=createDurableDirectRecovery({persistent:storage(),session:storage(),current:()=>current,origin:()=> 'https://devflow.example'});assert.equal(noIssuer.record(item),false);assert.deepEqual(noIssuer.list(),[]);
});
test('ignores malformed or forged persistent records and refuses unsafe locators',()=>{
 const persistent=storage(),flow=createDurableDirectRecovery({persistent,session:storage(),current:()=>actor,origin:()=> 'https://devflow.example'});assert.equal(flow.record({...item,project:'../bad'}),false);persistent.setItem('msgflow:direct-create:v2:forged','{"owner":"alice"}');assert.deepEqual(flow.list(),[]);
});
test('does not automatically attribute old unscoped records to a different issuer',()=>{const session=storage();session.setItem('msgflow:direct-create-recovery',JSON.stringify([{owner:'alice',ownerTenant:'team',origin:'https://devflow.example',tenant:'dev-team',project:'project',workItemId:item.workItemId}]));const flow=createDurableDirectRecovery({persistent:storage(),session,current:()=>actor,origin:()=> 'https://devflow.example'});assert.deepEqual(flow.list(),[]);assert.ok(session.getItem('msgflow:direct-create-recovery'));});
