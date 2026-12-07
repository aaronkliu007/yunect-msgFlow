const {test}=require('node:test');
const assert=require('node:assert/strict');
const {createDiscussionCreate}=require('../msgflow-app/src/main/resources/static/assets/devflow-discussion-create.js');

test('retries uncertain or pending creation with the original request and clears secrets after success',async()=>{
  const sent=[],states=[],pending=[],settled=[];let attempt=0;
  const flow=createDiscussionCreate({makeId:()=> '7c85226c-e30c-4e58-98b2-990810b084e5',onChange:s=>states.push(s),onPending:x=>pending.push(x),onLinked:x=>settled.push(x),send:async(key,request)=>{sent.push({key,request});if(++attempt===1)throw new Error('network');return {workItemId:request.confirmation.workItemId,state:attempt===2?'CREATED_PENDING':'LINKED'};}});
  const input={key:'dfk_'+'a'.repeat(43),tenant:'team',project:'project',grantId:'9c85226c-e30c-4e58-98b2-990810b084e5',secret:'grant1-6c85226c-e30c-4e58-98b2-990810b084e5',title:'交付事项',type:'TASK',description:'讨论摘要'};
  await flow.submit(input);assert.equal(flow.state().phase,'uncertain');
  await flow.submit({...input,title:'改变标题'});assert.equal(flow.state().phase,'pending');
  await flow.submit(input);assert.equal(flow.state().phase,'linked');assert.deepEqual(sent[0],sent[1]);assert.deepEqual(sent[1],sent[2]);
  assert.ok(states.every(state=>!JSON.stringify(state).includes(input.key)&&!JSON.stringify(state).includes(input.secret)));
  assert.equal(flow.hasPending(),false);
  assert.equal(pending.length,1);assert.deepEqual(pending[0],{tenant:'team',project:'project',workItemId:'7c85226c-e30c-4e58-98b2-990810b084e5'});assert.deepEqual(settled,pending);
});
