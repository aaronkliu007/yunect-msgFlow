const {test}=require('node:test');const assert=require('node:assert/strict');
const {createRequirementFromDiscussion}=require('../msgflow-app/src/main/resources/static/assets/devflow-requirement-create.js');
test('retries the same requirement and source after an uncertain association',async()=>{
  const calls=[],states=[],pending=[];let failures=0;
  const flow=createRequirementFromDiscussion({makeId:()=> '48ce90ea-6206-46a6-b00a-a2c7356a9046',verifyMessages:async(c,ids)=>calls.push(['verify',c,ids]),
    create:async(key,body)=>{calls.push(['create',key,body]);return {id:body.id,title:body.title,version:1}},
    link:async(key,body)=>{calls.push(['link',key,body]);if(!failures++)throw new Error('response lost')},onPending:item=>pending.push(item),onChange:state=>states.push(state.phase)});
  const input={key:'dfk_'+'a'.repeat(43),tenant:'t',project:'p',conversation:'room',messageIds:['one'],title:'需求',description:'说明'};
  await flow.submit(input);assert.equal(flow.state().phase,'uncertain');assert.equal(flow.hasPending(),true);
  await flow.submit({...input,title:'不应覆盖原请求'});assert.equal(flow.state().phase,'linked');assert.equal(flow.hasPending(),false);
  assert.deepEqual(calls[1],calls[4]);assert.deepEqual(calls[2],calls[5]);assert.deepEqual(states,['sending','uncertain','sending','linked']);
  assert.equal(pending.length,1);assert.equal(JSON.stringify(pending).includes(input.key),false);assert.equal(JSON.stringify(pending).includes(input.description),false);
});
test('does not create a requirement when messages cannot be read',async()=>{
  let created=false;const flow=createRequirementFromDiscussion({makeId:()=> 'id',verifyMessages:async()=>{const error=new Error('denied');error.status=404;throw error},create:async()=>{created=true},link:async()=>{}});
  await flow.submit({key:'dfk_'+'a'.repeat(43),tenant:'t',project:'p',conversation:'room',messageIds:['one'],title:'需求',description:''});assert.equal(created,false);assert.equal(flow.state().phase,'unavailable');
});
