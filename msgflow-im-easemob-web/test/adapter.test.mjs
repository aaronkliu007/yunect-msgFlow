import {test} from 'node:test';import assert from 'node:assert/strict';
import {createEasemobRefresh} from '../src/adapter.mjs';

function fixture(){
  const handlers={},chats={},calls=[];
  const client={chatManager:{addEventHandler:(id,value)=>{chats[id]=value},removeEventHandler:id=>{delete chats[id]}},addEventHandler:(id,value)=>{handlers[id]=value},removeEventHandler:id=>{delete handlers[id]},login:async input=>{calls.push(['login',input])},logout:async()=>{calls.push(['logout'])},renewToken:async token=>{calls.push(['renew',token])}};
  return {client,handlers,chats,calls,sdk:{ChatClient:{init:()=>client},ChatManager:{}}};
}
test('only a refresh hint triggers a bounded notification, and stopping ignores late callbacks',async()=>{
  const f=fixture();let refresh=0,run;const adapter=createEasemobRefresh({sdk:f.sdk,getCredential:async()=>({appKey:'org#app',userId:'user',token:'secret'}),onRefresh:()=>refresh++,schedule:fn=>{run=fn;return 1},cancel:()=>{run=null}});
  await adapter.start();assert.deepEqual(f.calls[0],['login',{userId:'user',token:'secret'}]);
  const receive=Object.values(f.chats)[0].onMessage;
  receive({type:'text',body:{action:'msgflow.refresh.v1'}});assert.equal(run,undefined);
  receive({type:'cmd',body:{action:'msgflow.refresh.v1',params:{text:'untrusted'}}});receive({type:'cmd',body:{action:'msgflow.refresh.v1'}});assert.equal(refresh,0);run();assert.equal(refresh,1);
  await adapter.stop();receive({type:'cmd',body:{action:'msgflow.refresh.v1'}});assert.equal(refresh,1);assert.deepEqual(f.calls.at(-1),['logout']);
});
test('renews only the same account and rejects missing or changed credentials',async()=>{
  const f=fixture();let credentials={appKey:'org#app',userId:'user',token:'first'};const states=[];
  const adapter=createEasemobRefresh({sdk:f.sdk,getCredential:async()=>credentials,onState:s=>states.push(s)});
  await adapter.start();credentials={...credentials,token:'next'};await Object.values(f.handlers)[0].onTokenWillExpire();assert.deepEqual(f.calls.at(-1),['renew','next']);
  credentials={...credentials,userId:'other'};await Object.values(f.handlers)[0].onTokenWillExpire();assert.equal(states.at(-1),'unavailable');assert.deepEqual(f.calls.at(-1),['logout']);
  const invalid=createEasemobRefresh({sdk:f.sdk,getCredential:async()=>({appKey:'org#app',userId:'',token:'secret'})});await assert.rejects(()=>invalid.start());
});
test('stopping while credentials are pending prevents a late login',async()=>{
  const f=fixture();let resolve;const adapter=createEasemobRefresh({sdk:f.sdk,getCredential:()=>new Promise(done=>{resolve=done})});
  const starting=adapter.start();await adapter.stop();resolve({appKey:'org#app',userId:'user',token:'secret'});await starting;
  assert.deepEqual(f.calls,[]);assert.equal(Object.keys(f.handlers).length,0);
});
test('reports login failure without exposing the credential or vendor error',async()=>{
  const f=fixture();f.client.login=async()=>{throw new Error('vendor exposed secret')};const states=[];
  const adapter=createEasemobRefresh({sdk:f.sdk,getCredential:async()=>({appKey:'org#app',userId:'user',token:'secret'}),onState:value=>states.push(value)});
  await assert.rejects(adapter.start(),error=>error.message==='IM connection unavailable');
  assert.deepEqual(f.calls.at(-1),['logout']);assert.equal(states.at(-1),'unavailable');assert.equal(Object.keys(f.chats).length,0);
});
test('logout errors do not leak vendor details or keep handlers registered',async()=>{
  const f=fixture();f.client.logout=async()=>{throw new Error('secret vendor detail')};const states=[];
  const adapter=createEasemobRefresh({sdk:f.sdk,getCredential:async()=>({appKey:'org#app',userId:'user',token:'secret'}),onState:value=>states.push(value)});
  await adapter.start();await assert.rejects(adapter.stop(),error=>error.message==='IM disconnect unavailable');
  assert.equal(states.at(-1),'unavailable');assert.equal(Object.keys(f.handlers).length,0);assert.equal(Object.keys(f.chats).length,0);
});
test('still logs out if handler cleanup fails',async()=>{
  const f=fixture();f.client.chatManager.removeEventHandler=()=>{throw new Error('cleanup failed')};
  const adapter=createEasemobRefresh({sdk:f.sdk,getCredential:async()=>({appKey:'org#app',userId:'user',token:'secret'})});
  await adapter.start();await assert.rejects(adapter.stop(),/IM disconnect unavailable/);
  assert.deepEqual(f.calls.at(-1),['logout']);assert.equal(Object.keys(f.handlers).length,0);
});
