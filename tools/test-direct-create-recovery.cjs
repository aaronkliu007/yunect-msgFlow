const {test}=require('node:test');
const assert=require('node:assert/strict');
const {createDirectRecovery}=require('../msgflow-app/src/main/resources/static/assets/direct-create-recovery.js');

test('retains only an owner-scoped work-item locator for the configured product',()=>{
  const data=new Map(),store={getItem:k=>data.get(k),setItem:(k,v)=>data.set(k,v)};
  let user={subjectId:'alice',tenantId:'chat-team'},origin='https://devflow.example';
  const flow=createDirectRecovery({store,current:()=>user,origin:()=>origin});
  const item={tenant:'dev-team',project:'project',workItemId:'7c85226c-e30c-4e58-98b2-990810b084e5',key:'secret',description:'private discussion'};
  assert.equal(flow.record(item),true);assert.equal(flow.list().length,1);
  const stored=[...data.values()].join('');assert.ok(!stored.includes('secret')&&!stored.includes('private discussion'));
  user={subjectId:'bob',tenantId:'chat-team'};assert.equal(flow.list().length,0);
  user={subjectId:'alice',tenantId:'chat-team'};origin='https://other.example';assert.equal(flow.list().length,0);
  origin='https://devflow.example';const record=flow.list()[0];flow.forget(record);assert.equal(flow.list().length,0);
  user={subjectId:'staff/42',tenantId:'chat-team'};assert.equal(flow.record(item),true);assert.equal(flow.list().length,1);
});

test('handles unavailable storage and rejects malformed locators',()=>{
  const user={subjectId:'alice',tenantId:'team'};
  const broken=createDirectRecovery({store:{getItem(){throw Error('blocked')},setItem(){throw Error('blocked')}},current:()=>user,origin:()=> 'https://devflow.example'});
  assert.equal(broken.record({tenant:'team',project:'project',workItemId:'7c85226c-e30c-4e58-98b2-990810b084e5'}),false);assert.deepEqual(broken.list(),[]);
  const store={getItem:()=>null,setItem:()=>{}};const flow=createDirectRecovery({store,current:()=>user,origin:()=> 'https://devflow.example'});
  assert.equal(flow.record({tenant:'team',project:'bad/path',workItemId:'7c85226c-e30c-4e58-98b2-990810b084e5'}),false);
});


test('preserves a safe discussion locator without storing discussion content or credentials',()=>{
  const data=new Map(),store={getItem:k=>data.get(k),setItem:(k,v)=>data.set(k,v)};
  const flow=createDirectRecovery({store,current:()=>({subjectId:'alice',tenantId:'team'}),origin:()=> 'https://devflow.example'});
  const base={tenant:'dev-team',project:'project',workItemId:'7c85226c-e30c-4e58-98b2-990810b084e5'};
  assert.equal(flow.record({...base,source:{conversation:'room-1',messageId:'message-1',content:'private',secret:'secret'}}),true);
  assert.deepEqual(flow.list()[0].source,{conversation:'room-1',messageId:'message-1'});
  const raw=[...data.values()].join('');assert.ok(!raw.includes('private')&&!raw.includes('secret'));
  const other={...base,workItemId:'8c85226c-e30c-4e58-98b2-990810b084e5',source:{conversation:'../unsafe',messageId:'message-1'}};
  assert.equal(flow.record(other),true);assert.equal(flow.list()[1].source,undefined);
});


test('preserves an ordered bounded set of selected message locators',()=>{
  const data=new Map(),store={getItem:k=>data.get(k),setItem:(k,v)=>data.set(k,v)};
  const flow=createDirectRecovery({store,current:()=>({subjectId:'alice',tenantId:'team'}),origin:()=> 'https://devflow.example'});
  const base={tenant:'team',project:'project',workItemId:'7c85226c-e30c-4e58-98b2-990810b084e5'};
  assert.equal(flow.record({...base,source:{conversation:'room',messageIds:['m1','m2'],content:'private'}}),true);
  assert.deepEqual(flow.list()[0].source,{conversation:'room',messageIds:['m1','m2']});
  assert.ok(![...data.values()].join('').includes('private'));
  const bad={...base,workItemId:'8c85226c-e30c-4e58-98b2-990810b084e5',source:{conversation:'room',messageIds:['m1','m1']}};
  assert.equal(flow.record(bad),true);assert.equal(flow.list()[1].source,undefined);
});
