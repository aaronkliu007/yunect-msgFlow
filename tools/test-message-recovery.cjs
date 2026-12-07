const {test}=require('node:test');
const assert=require('node:assert/strict');
const {createMessageRecovery}=require('../msgflow-app/src/main/resources/static/assets/message-recovery.js');
const id='48ce90ea-6206-46a6-b00a-a2c7356a9046';
function storage(){const map=new Map();return {getItem:key=>map.get(key)||null,setItem:(key,value)=>map.set(key,value)};}
test('retains only a bounded locator for the current employee',()=>{
  const store=storage(),user={subjectId:'alice',tenantId:'tenant'};const recovery=createMessageRecovery({store,current:()=>user});
  assert.equal(recovery.record({conversation:'room',messageId:id,content:'secret text'}),true);
  const record=recovery.list()[0];assert.deepEqual(record,{owner:'alice',tenant:'tenant',conversation:'room',messageId:id});
  assert.equal(store.getItem('msgflow:message-recovery').includes('secret text'),false);
  const other=createMessageRecovery({store,current:()=>({subjectId:'bob',tenantId:'tenant'})});assert.deepEqual(other.list(),[]);
  assert.equal(recovery.record({conversation:'room',messageId:id}),true);assert.equal(recovery.list().length,1);
  recovery.forget(record);assert.deepEqual(recovery.list(),[]);
});
test('checks message access without interpreting missing as unsent',async()=>{
  const store=storage(),user={subjectId:'alice',tenantId:'tenant'};let response={messageId:id,content:'private'};
  const recovery=createMessageRecovery({store,current:()=>user,read:async()=>response});recovery.record({conversation:'room',messageId:id});
  const item=recovery.list()[0];assert.deepEqual(await recovery.check(item),{kind:'found'});assert.equal(recovery.list().length,1);
  response={messageId:'wrong'};await assert.rejects(()=>recovery.check(item));assert.equal(recovery.list().length,1);
});
test('late checks after account changes cannot reveal or clear another user record',async()=>{
  const store=storage();let user={subjectId:'alice',tenantId:'tenant'},finish;const recovery=createMessageRecovery({store,current:()=>user,read:()=>new Promise(resolve=>{finish=resolve;})});
  recovery.record({conversation:'room',messageId:id});const pending=recovery.check(recovery.list()[0]);user={subjectId:'bob',tenantId:'tenant'};finish({messageId:id});
  assert.deepEqual(await pending,{kind:'stale'});assert.deepEqual(recovery.list(),[]);
});
test('unavailable storage, limits and denied reads leave records safe',async()=>{
  const user={subjectId:'alice',tenantId:'tenant'},store=storage();const recovery=createMessageRecovery({store,current:()=>user,read:async()=>{throw Object.assign(new Error('not found'),{status:404});}});
  for(let n=0;n<20;n++){const next=`48ce90ea-6206-46a6-b00a-${String(n).padStart(12,'0')}`;assert.equal(recovery.record({conversation:'room',messageId:next}),true);}
  assert.equal(recovery.record({conversation:'room',messageId:id}),false);const item=recovery.list()[0];await assert.rejects(()=>recovery.check(item),error=>error.status===404);assert.equal(recovery.list().length,20);
  const blocked=createMessageRecovery({store:{getItem(){throw new Error('blocked');}},current:()=>user});assert.equal(blocked.record({conversation:'room',messageId:id}),false);assert.deepEqual(blocked.list(),[]);
});
