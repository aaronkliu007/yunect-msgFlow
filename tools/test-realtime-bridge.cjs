const {test}=require('node:test');
const assert=require('node:assert/strict');
const {createRealtimeBridge}=require('../msgflow-app/src/main/resources/static/assets/realtime-bridge.js');

test('disabled capability never loads SDK or requests user credentials',async()=>{
  let loads=0,credentials=0;
  const bridge=createRealtimeBridge({capability:async()=>false,load:async()=>{loads++;},credential:async()=>{credentials++;}});
  await bridge.start();assert.equal(loads,0);assert.equal(credentials,0);await bridge.stop();
});

test('only live adapter hints reach the page and stop invalidates old callbacks',async()=>{
  let options,stopped=0,hints=0,requested=0;
  const bridge=createRealtimeBridge({capability:async()=>true,load:async()=>({createEasemobRefreshAdapter:input=>{options=input;return {start:async()=>{await input.getCredential();},stop:async()=>{stopped++;}};}}),credential:async()=>{requested++;return {token:'user-token'};},onRefresh:()=>hints++});
  await bridge.start();assert.equal(requested,1);options.onRefresh();assert.equal(hints,1);
  await bridge.stop();options.onRefresh();assert.equal(hints,1);assert.equal(stopped,1);
});

test('network failure retries later and stop cancels retry',async()=>{
  let runs=0,run,cancelled=0;
  const bridge=createRealtimeBridge({capability:async()=>true,load:async()=>{runs++;throw new Error('offline');},credential:async()=>{},schedule:fn=>{run=fn;return 7;},cancel:()=>{cancelled++;}});
  await bridge.start();assert.equal(runs,1);assert.equal(typeof run,'function');
  await bridge.stop();assert.equal(cancelled,1);run();await new Promise(resolve=>setImmediate(resolve));assert.equal(runs,1);
});

test('authentication failure closes connection rather than scheduling retries',async()=>{
  let scheduled=0,loggedOut=0;
  const bridge=createRealtimeBridge({capability:async()=>true,load:async()=>({createEasemobRefreshAdapter:input=>({start:async()=>input.getCredential(),stop:async()=>{}})}),
    credential:async()=>{const error=new Error('expired');error.login=true;throw error;},onAuthFailure:()=>{loggedOut++;},schedule:()=>{scheduled++;return 1;}});
  await bridge.start();assert.equal(loggedOut,1);assert.equal(scheduled,0);
});

test('a failed capability check is retried before loading the SDK',async()=>{
  let checks=0,loads=0,run;
  const bridge=createRealtimeBridge({capability:async()=>{checks++;if(checks===1)throw new Error('offline');return false;},
    load:async()=>{loads++;},credential:async()=>{},schedule:fn=>{run=fn;return 1;},cancel:()=>{}});
  await bridge.start();run();await new Promise(resolve=>setImmediate(resolve));
  assert.equal(checks,2);assert.equal(loads,0);await bridge.stop();
});

test('bursts are bounded and the final hint causes a trailing refresh',async()=>{
  let options,hints=0,time=1000,run,delay,cancelled=0;
  const bridge=createRealtimeBridge({capability:async()=>true,load:async()=>({createEasemobRefreshAdapter:input=>{options=input;return {start:async()=>{},stop:async()=>{}};}}),
    credential:async()=>{},onRefresh:()=>hints++,now:()=>time,schedule:(fn,ms)=>{run=fn;delay=ms;return 4;},cancel:()=>{cancelled++;}});
  await bridge.start();options.onRefresh();time+=500;options.onRefresh();options.onRefresh();
  assert.equal(hints,1);assert.equal(delay,500);assert.equal(typeof run,'function');
  time+=500;run();assert.equal(hints,2);
  time+=200;options.onRefresh();const stale=run;await bridge.stop();assert.equal(cancelled,1);stale();assert.equal(hints,2);
});
test('disconnected SDK retries once and ignores callbacks from the old connection',async()=>{
  const options=[];let stopped=0,scheduled=[];
  const bridge=createRealtimeBridge({capability:async()=>true,load:async()=>({createEasemobRefreshAdapter:input=>{
    options.push(input);return {start:async()=>{},stop:async()=>{stopped++;}};}}),credential:async()=>{},
    schedule:fn=>{scheduled.push(fn);return scheduled.length;},cancel:()=>{}});
  await bridge.start();options[0].onState('connected');options[0].onState('disconnected');options[0].onState('disconnected');
  assert.equal(scheduled.length,1);scheduled[0]();await new Promise(resolve=>setImmediate(resolve));
  assert.equal(stopped,1);assert.equal(options.length,2);
  options[0].onState('unavailable');assert.equal(scheduled.length,1);
  await bridge.stop();
});

test('SDK reconnect cancels pending retry and invalidates an already queued callback',async()=>{
  let options,run,cancelled=0,loads=0;
  const bridge=createRealtimeBridge({capability:async()=>true,load:async()=>{loads++;return {createEasemobRefreshAdapter:input=>{
    options=input;return {start:async()=>{},stop:async()=>{}};}};},credential:async()=>{},
    schedule:fn=>{run=fn;return 9;},cancel:id=>{assert.equal(id,9);cancelled++;}});
  await bridge.start();options.onState('disconnected');const stale=run;options.onState('connected');
  assert.equal(cancelled,1);stale();await new Promise(resolve=>setImmediate(resolve));assert.equal(loads,1);
  await bridge.stop();
});

test('the real adapter forwards SDK disconnection into a fresh login',async()=>{
  const {createEasemobRefresh}=await import('../msgflow-im-easemob-web/src/adapter.mjs');
  let handlers={},run,logins=0,logouts=0;
  const client={chatManager:{addEventHandler:()=>{},removeEventHandler:()=>{}},
    addEventHandler:(key,value)=>{handlers[key]=value;},removeEventHandler:key=>{delete handlers[key];},
    login:async()=>{logins++;},logout:async()=>{logouts++;}};
  const sdk={ChatClient:{init:()=>client},ChatManager:{}};
  const bridge=createRealtimeBridge({capability:async()=>true,
    load:async()=>({createEasemobRefreshAdapter:input=>createEasemobRefresh({...input,sdk})}),
    credential:async()=>({appKey:'org#app',userId:'user',token:'temporary-user-token'}),
    schedule:fn=>{run=fn;return 1;},cancel:()=>{}});
  await bridge.start();const old=Object.values(handlers)[0];assert.equal(logins,1);
  old.onDisconnected();assert.equal(typeof run,'function');run();await new Promise(resolve=>setImmediate(resolve));
  assert.equal(logouts,1);assert.equal(logins,2);assert.notEqual(Object.values(handlers)[0],old);
  await bridge.stop();
});

test('real adapter and bridge preserve a final burst hint without exposing message content',async()=>{
  const {createEasemobRefresh}=await import('../msgflow-im-easemob-web/src/adapter.mjs');
  let time=0,next=0,refreshes=0,handlers={},chatHandlers={};const timers=new Map();
  const schedule=(fn,ms)=>{const id=++next;timers.set(id,{fn,at:time+ms});return id;},cancel=id=>timers.delete(id);
  function advance(target){while(true){const entry=[...timers.entries()].filter(([,value])=>value.at<=target).sort((a,b)=>a[1].at-b[1].at)[0];if(!entry)break;timers.delete(entry[0]);time=entry[1].at;entry[1].fn();}time=target;}
  const client={chatManager:{addEventHandler:(id,value)=>{chatHandlers[id]=value;},removeEventHandler:id=>{delete chatHandlers[id];}},
    addEventHandler:(id,value)=>{handlers[id]=value;},removeEventHandler:id=>{delete handlers[id];},login:async()=>{},logout:async()=>{}};
  const sdk={ChatClient:{init:()=>client},ChatManager:{}};
  const bridge=createRealtimeBridge({capability:async()=>true,load:async()=>({createEasemobRefreshAdapter:input=>createEasemobRefresh({...input,sdk,schedule,cancel})}),
    credential:async()=>({appKey:'org#app',userId:'user',token:'temporary'}),onRefresh:()=>{refreshes++;},now:()=>time,schedule,cancel});
  await bridge.start();const receive=Object.values(chatHandlers)[0].onMessage;
  receive({type:'cmd',body:{action:'msgflow.refresh.v1',params:{text:'untrusted'}}});advance(250);assert.equal(refreshes,1);
  advance(400);receive({type:'cmd',body:{action:'msgflow.refresh.v1'}});advance(650);assert.equal(refreshes,1);
  advance(1250);assert.equal(refreshes,2);assert.equal(timers.size,0);
  await bridge.stop();receive({type:'cmd',body:{action:'msgflow.refresh.v1'}});advance(3000);assert.equal(refreshes,2);
});
