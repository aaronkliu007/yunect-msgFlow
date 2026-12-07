const { test } = require('node:test');
const assert = require('node:assert/strict');
const { createDraftHandoff } = require('../msgflow-app/src/main/resources/static/assets/draft-handoff.js');
const id='48ce90ea-6206-46a6-b00a-a2c7356a9046';
const input={tenant:'tenant',projectId:'project',conversationId:'room',messageIds:['m1'],text:'私密草稿'};
const url=`https://devflow.example.test/#/discussion-draft?tenant=tenant&project=project&id=${id}`;

test('uncertain submission retries the exact request and returns only a validated destination',async()=>{
  const requests=[];let calls=0;
  const flow=createDraftHandoff({makeId:()=>id,send:async body=>{requests.push(JSON.stringify(body));if(++calls===1)throw Object.assign(new Error('offline'),{status:503});return {draftId:id,projectId:'project',url};}});
  await flow.submit(input);assert.equal(flow.state().phase,'uncertain');
  await flow.submit({...input,text:'changed'});assert.equal(requests[1],requests[0]);assert.equal(flow.state().phase,'ready');assert.equal(flow.state().url,url);
  assert.equal(requests[0].includes('tenant'),false);
});

test('does not expose unsafe or mismatched links and ignores late responses after reset',async()=>{
  for(const bad of [`javascript:alert(1)`,`https://devflow.example.test/#/discussion-draft?tenant=other&project=project&id=${id}`,`${url}&text=secret`]){
    const flow=createDraftHandoff({makeId:()=>id,send:async()=>({draftId:id,projectId:'project',url:bad})});
    await flow.submit(input);assert.equal(flow.state().phase,'uncertain');assert.equal(flow.state().url,null);
  }
  let finish;const flow=createDraftHandoff({makeId:()=>id,send:()=>new Promise(resolve=>{finish=resolve;})});
  const pending=flow.submit(input);flow.reset();finish({draftId:id,projectId:'project',url});await pending;
  assert.equal(flow.state().phase,'idle');assert.equal(flow.state().url,null);
});

test('records only a recovery locator before submission and validates recovered links',async()=>{
  const saved=[];let sends=0;
  const flow=createDraftHandoff({makeId:()=>id,onPending:value=>saved.push(value),send:async()=>{sends++;throw new Error('offline')},recover:async()=>({draftId:id,projectId:'project',url})});
  await flow.submit(input);await flow.submit(input);
  assert.equal(sends,2);assert.deepEqual(saved,[{tenant:'tenant',projectId:'project',draftId:id}]);
  assert.equal(JSON.stringify(saved).includes('私密草稿'),false);
  assert.equal((await flow.recover(saved[0])).url,url);
  const bad=createDraftHandoff({makeId:()=>id,send:async()=>{},recover:async()=>({draftId:id,projectId:'project',url:url+'&text=secret'})});
  await assert.rejects(()=>bad.recover(saved[0]));
});
test('marks only the matching delivered draft as completed',async()=>{
  const flow=createDraftHandoff({makeId:()=>id,send:async()=>({draftId:id,projectId:'project',url})});
  await flow.submit(input);
  flow.complete({tenant:'other',projectId:'project',draftId:id});assert.equal(flow.state().phase,'ready');
  flow.complete({tenant:'tenant',projectId:'project',draftId:id});assert.equal(flow.state().phase,'completed');assert.equal(flow.state().url,null);
  await flow.submit(input);assert.equal(flow.state().phase,'completed');
});
