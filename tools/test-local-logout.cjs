const {test}=require('node:test');
const assert=require('node:assert/strict');
const {createLocalLogout,createSessionLogoutNotifier}=require('../msgflow-app/src/main/resources/static/assets/local-logout.js');
test('requires a CSRF token and only confirms a no-content response',async()=>{
  let token=null,calls=0,status=204;
  const logout=createLocalLogout({csrf:()=>token,post:async value=>{assert.equal(value,'csrf');calls++;return status;}});
  assert.equal(await logout(),false);assert.equal(calls,0);token='csrf';status=403;assert.equal(await logout(),false);
  status=204;assert.equal(await logout(),true);assert.equal(calls,2);
});
test('does not report success on network failure',async()=>{
  const logout=createLocalLogout({csrf:()=> 'csrf',post:async()=>{throw new Error('offline')}});
  assert.equal(await logout(),false);
});
test('another tab rechecks its session before clearing signed-out content',async()=>{
  const name='logout-test-'+crypto.randomUUID(),user={subjectId:'alice',tenantId:'tenant'};let verifyCalls=0,invalid=0,complete;
  const done=new Promise(resolve=>{complete=resolve;});
  const receiver=createSessionLogoutNotifier({open:()=>new BroadcastChannel(name),current:()=>user,verify:async()=>{verifyCalls++;throw Object.assign(new Error('expired'),{login:true});},onInvalid:()=>{invalid++;complete();}});
  const sender=createSessionLogoutNotifier({open:()=>new BroadcastChannel(name)});
  try {sender.notify();await Promise.race([done,new Promise((_,reject)=>setTimeout(()=>reject(new Error('no notification')),1500))]);assert.equal(verifyCalls,1);assert.equal(invalid,1);}
  finally{receiver.close();sender.close();}
});
test('valid or changed sessions and transient errors never clear another login',async()=>{
  const channel={close(){},postMessage(){}};let user={subjectId:'alice',tenantId:'tenant'},invalid=0,unavailable=0,finish;
  const receiver=createSessionLogoutNotifier({open:()=>channel,current:()=>user,verify:()=>new Promise((resolve,reject)=>{finish={resolve,reject};}),onInvalid:()=>invalid++,onUnavailable:()=>unavailable++});
  channel.onmessage({data:'irrelevant'});assert.equal(finish,undefined);
  channel.onmessage({data:'session-ended'});finish.resolve({subjectId:'alice',tenantId:'tenant'});await new Promise(setImmediate);assert.equal(invalid,0);
  channel.onmessage({data:'session-ended'});finish.reject(new Error('offline'));await new Promise(setImmediate);assert.equal(invalid,0);assert.equal(unavailable,1);
  channel.onmessage({data:'session-ended'});user={subjectId:'bob',tenantId:'tenant'};finish.reject(Object.assign(new Error('expired'),{login:true}));await new Promise(setImmediate);assert.equal(invalid,0);
  receiver.close();
});
test('clears the old page when server identity belongs to another employee',async()=>{
  const channel={close(){},postMessage(){}};let invalid=0;
  const user={subjectId:'alice',tenantId:'tenant'};
  const stable=createSessionLogoutNotifier({open:()=>channel,current:()=>user,verify:async()=>({subjectId:'bob',tenantId:'tenant'}),onInvalid:()=>invalid++});
  channel.onmessage({data:'session-ended'});await new Promise(setImmediate);assert.equal(invalid,1);stable.close();
});
test('clears the old page when the same subject belongs to a different issuer',async()=>{
 const channel={close(){},postMessage(){}},user={subjectId:'alice',tenantId:'tenant',issuer:'https://first.example'};let invalid=0;
 const notifier=createSessionLogoutNotifier({open:()=>channel,current:()=>user,verify:async()=>({...user,issuer:'https://second.example'}),onInvalid:()=>invalid++});
 channel.onmessage({data:'session-ended'});await new Promise(setImmediate);assert.equal(invalid,1);notifier.close();
});
test('keeps content protected on verification failure and restores it only after successful retry',async()=>{
  const channel={close(){},postMessage(){}},user={subjectId:'alice',tenantId:'tenant'},events=[];let fail=true;
  const receiver=createSessionLogoutNotifier({open:()=>channel,current:()=>user,onChecking:()=>events.push('checking'),onUnavailable:()=>events.push('unavailable'),onValid:()=>events.push('valid'),
    verify:async()=>{if(fail)throw new Error('offline');return {subjectId:'alice',tenantId:'tenant'};}});
  channel.onmessage({data:'session-ended'});await new Promise(setImmediate);assert.deepEqual(events,['checking','unavailable']);
  fail=false;await receiver.recheck();assert.deepEqual(events,['checking','unavailable','checking','valid']);receiver.close();
});
