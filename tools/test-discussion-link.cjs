const { test } = require('node:test');
const assert = require('node:assert/strict');
const { parseConversationSourceLink,parseRequirementSourceLink,parseDiscussionLink,parseDraftCompletionLink,resolveDraftCompletion,forgetCompletedHandoff,createCompletionNotifier } = require('../msgflow-app/src/main/resources/static/assets/discussion-link.js');
test('requirement source accepts only unambiguous object identifiers',()=>{
  const id='48ce90ea-6206-46a6-b00a-a2c7356a9046';
  assert.deepEqual(parseRequirementSourceLink(`#/requirement-source?tenant=team&project=delivery&id=${id}`),{tenant:'team',project:'delivery',id});
  for(const hash of [`#/requirement-source?tenant=team&project=delivery&id=${id}&key=secret`,`#/requirement-source?tenant=team&project=..&id=${id}`,`#/requirement-source?tenant=team&project=delivery&id=${id}&id=${id}`])assert.equal(parseRequirementSourceLink(hash),null);
});
const id = '48ce90ea-6206-46a6-b00a-a2c7356a9046';
test('accepts only exact discussion links with bounded safe identifiers', () => {
  assert.deepEqual(parseDiscussionLink(`#/discussion?project=%E7%A0%94%E5%8F%91&id=${id}`), { project: '研发', id });
  for (const hash of [`#/discussion?project=p&id=${id}&id=${id}`, `#/discussion?project=p&id=${id}&extra=secret`, `#/discussion?project=..&id=${id}`, `#/discussion?project=a%2Fb&id=${id}`, `#/discussion?project=p&id=bad`, '#other']) assert.equal(parseDiscussionLink(hash), null);
});
test('other tabs confirm the completed draft before removing their own recovery record',async()=>{
  const name='test-'+crypto.randomUUID(),user={subjectId:'a',tenantId:'t'},link={project:'p',id};let calls=0,release;
  const completed=new Promise(resolve=>{release=resolve});
  const receiver=createCompletionNotifier({open:()=>new BroadcastChannel(name),current:()=>user,has:()=>true,
    verify:async value=>{calls++;assert.deepEqual(value,link);return {project:'p',id};},completed:value=>{assert.deepEqual(value,link);release();}});
  const sender=createCompletionNotifier({open:()=>new BroadcastChannel(name)});
  try {sender.notify(link);await Promise.race([completed,new Promise((_,reject)=>setTimeout(()=>reject(new Error('no notification')),1500))]);assert.equal(calls,1);}
  finally {receiver.close();sender.close();}
});
test('keeps the record if verification fails or the logged-in user changes',async()=>{
  const channel={close(){},postMessage(){}};let user={subjectId:'a',tenantId:'t'},calls=0,cleared=0,finish;
  const notifier=createCompletionNotifier({open:()=>channel,current:()=>user,has:()=>true,
    verify:()=>{calls++;return new Promise((resolve,reject)=>{finish={resolve,reject};});},completed:()=>cleared++});
  channel.onmessage({data:{project:'p',id,extra:'unexpected'}});assert.equal(calls,0);
  channel.onmessage({data:{project:'p',id}});assert.equal(calls,1);finish.reject(new Error('access denied'));await new Promise(setImmediate);assert.equal(cleared,0);
  channel.onmessage({data:{project:'p',id}});assert.equal(calls,2);user={subjectId:'b',tenantId:'t'};finish.resolve();await new Promise(setImmediate);assert.equal(cleared,0);
  notifier.close();
});
test('only accepts the work item from a matching completion response',async()=>{
  const link={project:'p',id},work='48ce90ea-6206-46a6-b00a-a2c7356a9047';let called;
  const result=await resolveDraftCompletion(link,async(path,body)=>{called={path,body};return {projectId:'p',workItemId:work};});
  assert.deepEqual(result,{project:'p',id:work});assert.deepEqual(called,{path:`/api/discussion-draft-handoffs/${id}/complete`,body:{projectId:'p'}});
  await assert.rejects(()=>resolveDraftCompletion(link,async()=>({projectId:'other',workItemId:work})));
  await assert.rejects(()=>resolveDraftCompletion(link,async()=>({projectId:'p',workItemId:'bad'})));
});
test('accepts only a result locator without source content',()=>{
  assert.deepEqual(parseDraftCompletionLink(`#/draft-completion?project=p&id=${id}`),{project:'p',id});
  for(const value of [`#/draft-completion?project=p&id=${id}&text=secret`,`#/draft-completion?project=p&id=${id}&id=${id}`,`#/draft-completion?project=../admin&id=${id}`])assert.equal(parseDraftCompletionLink(value),null);
});
test('removes only the completed draft for the current employee and tenant',()=>{
  const other='48ce90ea-6206-46a6-b00a-a2c7356a9047';
  const records=[{owner:'a',tenant:'t',projectId:'p',draftId:id},{owner:'a',tenant:'t',projectId:'p',draftId:other},{owner:'b',tenant:'t',projectId:'p',draftId:id},{owner:'a',tenant:'other',projectId:'p',draftId:id},{owner:'a',tenant:'t',projectId:'other',draftId:id}];
  let stored=JSON.stringify(records);const storage={getItem:()=>stored,setItem:(_,value)=>{stored=value;}};
  forgetCompletedHandoff(storage,{subjectId:'a',tenantId:'t'},{project:'p',id});
  assert.deepEqual(JSON.parse(stored),records.slice(1));
  forgetCompletedHandoff(storage,null,{project:'p',id});
  assert.deepEqual(JSON.parse(stored),records.slice(1));
  assert.doesNotThrow(()=>forgetCompletedHandoff({getItem:()=>{throw new Error('blocked');}},{subjectId:'a',tenantId:'t'},{project:'p',id}));
});

test('accepts only bounded source references and no message content',()=>{
  assert.deepEqual(parseConversationSourceLink('#/conversation-source?conversation=room&message=a&message=b'),{conversationId:'room',messageIds:['a','b']});
  for(const hash of ['#/conversation-source?conversation=room&message=a&message=a','#/conversation-source?conversation=room&message=a&text=secret','#/conversation-source?conversation=room','#/conversation-source?conversation=room&conversation=other&message=a'])assert.equal(parseConversationSourceLink(hash),null);
});
