const {test}=require('node:test');
const assert=require('node:assert/strict');
const {createDirectPublication}=require('../msgflow-app/src/main/resources/static/assets/direct-publication.js');

test('retries only the original publication after an uncertain response',async()=>{
  const requests=[],states=[];let attempts=0;
  const flow=createDirectPublication({send:async(key,request)=>{requests.push({key,request});if(++attempts===1)throw Error('response lost')},onChange:x=>states.push(x)});
  const input={key:'secret-key',tenant:'team',project:'p',grantId:'grant-id',secret:'grant-secret',workItemId:'work-id'};
  await flow.start(input);assert.equal(flow.state().phase,'uncertain');await flow.retry();assert.equal(flow.state().phase,'sent');
  assert.deepEqual(requests[0],requests[1]);assert.equal(requests.length,2);assert.ok(states.every(x=>!JSON.stringify(x).includes('secret')));
});

test('cannot duplicate an in-flight publication or apply a result after reset',async()=>{
  let done,calls=0;const flow=createDirectPublication({send:()=>{calls++;return new Promise(r=>done=r)}});
  const pending=flow.start({key:'key',tenant:'team',project:'p',grantId:'g',secret:'s',workItemId:'w'});await flow.retry();assert.equal(calls,1);flow.reset();done();await pending;assert.equal(flow.state().phase,'idle');
});
