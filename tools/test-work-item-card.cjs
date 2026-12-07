const { test } = require('node:test');
const assert = require('node:assert/strict');
const { cardPresentation,createCardVerifier } = require('../msgflow-app/src/main/resources/static/assets/work-item-card.js');
test('distinguishes restricted and authorized cards, rejects unsafe destinations', () => {
  assert.deepEqual(cardPresentation({restricted:true}),{kind:'restricted'});
  const valid={restricted:false,title:'修复问题',type:'TASK',url:'https://devflow.test/#/work-item?tenant=t&project=p&id=48ce90ea-6206-46a6-b00a-a2c7356a9046'};
  assert.equal(cardPresentation(valid).title,'修复问题');
  for(const url of ['javascript:alert(1)','http://devflow.test/#/work-item?tenant=t&project=p&id=48ce90ea-6206-46a6-b00a-a2c7356a9046','https://user@devflow.test/#/work-item?tenant=t&project=p&id=48ce90ea-6206-46a6-b00a-a2c7356a9046']) assert.throws(()=>cardPresentation({...valid,url}));
  assert.throws(()=>cardPresentation({...valid,type:'OTHER'}));
});
test('clears previous details while checking and ignores stale authorized responses', async () => {
  const pending=[],shown=[];
  const verify=createCardVerifier({request:()=>new Promise((resolve,reject)=>pending.push({resolve,reject})),show:value=>shown.push(value),stale:()=>false});
  const first=verify(), second=verify();
  assert.deepEqual(shown.map(x=>x.kind),['loading','loading']);
  pending[1].resolve({restricted:true}); await second;
  pending[0].resolve({restricted:false,title:'旧标题',type:'TASK',url:'https://devflow.test/#/work-item?tenant=t&project=p&id=48ce90ea-6206-46a6-b00a-a2c7356a9046'}); await first;
  assert.equal(shown.at(-1).kind,'restricted');assert.equal(shown.length,3);
  const third=verify();pending[2].reject(Object.assign(new Error('not found'),{status:404}));await third;
  assert.equal(shown.at(-1).kind,'missing');
  const fourth=verify();verify.hide();pending[3].resolve({restricted:true});await fourth;
  assert.equal(shown.at(-1).kind,'loading');
});
