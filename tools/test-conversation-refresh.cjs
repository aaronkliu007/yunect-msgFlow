const {test}=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs'),path=require('node:path');
const {JSDOM}=require('jsdom');

async function setup({stallFirstRead=false,workflowEnabled=false,workflowUnavailable=false,replyEnabled=false,replyUnavailable=false,pickerStatus=404,recoveryRecords=[],holdPicker=false,contactsStatus=404,groupStatus=404,directoryStatus=404,contextStatus=200}={}){
  const base=path.join(__dirname,'../msgflow-app/src/main/resources/static');
  const html=fs.readFileSync(path.join(base,'index.html'),'utf8');
  const dom=new JSDOM(html,{url:'https://msgflow.test/',runScripts:'outside-only'}),w=dom.window;
  const intervals=[];w.setInterval=(fn,ms)=>{intervals.push({fn,ms});return 0};w.BroadcastChannel=class{postMessage(){}close(){}};
  let rows=[{conversationId:'one',activityAt:'2026-01-01T00:00:00Z'},{conversationId:'two',activityAt:'2026-01-01T00:00:00Z'}],loads=0,visibility='visible',sent=false,releaseRead;
  const reads=[];const draftRequests=[];let replyChecks=0,pickerChecks=0,contactChecks=0,groupChecks=0,releasePicker;
  w.sessionStorage.setItem('msgflow:direct-create-recovery',JSON.stringify(recoveryRecords));
  Object.defineProperty(w.document,'visibilityState',{get:()=>visibility,configurable:true});
  w.fetch=async(url,options={})=>{const u=String(url);let status=200,data={};
    if(u==='/api/identity/me')data={subjectId:'alice',tenantId:'team'};
    else if(u==='/api/workflow/capability'){if(workflowUnavailable)status=503;else data={available:workflowEnabled};}
    else if(u==='/api/message-replies/capability'){replyChecks++;if(replyUnavailable)status=503;else data={available:replyEnabled};}
    else if(/^\/api\/conversations\/(one|two)\/message-replies\/references$/.test(u))data=[];
    else if(u==='/api/devflow/open/capability'){pickerChecks++;if(holdPicker)await new Promise(resolve=>{releasePicker=resolve});status=pickerStatus;if(status===200)data={available:true,origin:'https://devflow.test'};}
    else if(u==='/api/contacts/capability'){contactChecks++;status=contactsStatus;if(status===200)data={available:true};}
    else if(u==='/api/directory/capability'){status=directoryStatus;if(status===200)data={manage:false};}
    else if(u==='/api/group-conversations/capability'){groupChecks++;status=groupStatus;if(status===200)data={available:true};}
    else if(u.startsWith('/api/contacts?'))data={items:[{subjectId:'bob',displayName:'小李',organization:'研发'}],nextCursor:null};
    else if(u==='/api/direct-conversations'&&options.method==='POST')data={conversationId:'one'};
    else if(u==='/api/conversations/recent?limit=50'){loads++;data=rows;}
    else if(u==='/api/conversations/read-state/capability')data={available:stallFirstRead};
    else if(u==='/api/conversations/read-state/counts')data={one:1,two:1};
    else if(u==='/api/conversations/one/messages/details'){status=contextStatus;if(status===200)data=JSON.parse(options.body).messageIds.map(id=>({messageId:id,senderSubjectId:'bob',content:'讨论 '+id,createdAt:'2026-01-01T00:00:00Z'}));}
    else if(u==='/api/conversations/one/work-item-drafts'){draftRequests.push(JSON.parse(options.body));data={editableText:'整理的讨论',truncated:false};}
    else if(u==='/api/discussion-grants/capability')data={productOrigin:'https://devflow.test'};
    else if(u==='/api/conversations/one/discussion-grants')data={};
    else if(u==='/api/conversations/one/messages/message-one/context'){status=contextStatus;if(status===200)data={items:[{messageId:'message-one',senderSubjectId:'bob',content:'原讨论',createdAt:'2026-01-01T00:00:00Z'}],hasOlder:false,hasNewer:false};}
    else if(stallFirstRead&&u==='/api/conversations/read-state/one/read'){reads.push('one');await new Promise(resolve=>{releaseRead=resolve;});status=204;}
    else if(stallFirstRead&&u==='/api/conversations/read-state/two/read'){reads.push('two');status=204;}
    else if(stallFirstRead&&/^\/api\/conversations\/(one|two)\/messages\?limit=50$/.test(u)){const id=u.includes('/one/')?'one':'two';data=[{messageId:'message-'+id,senderSubjectId:'bob',content:'消息 '+id,createdAt:'2026-01-01T00:00:00Z'}];}
    else if(u==='/api/conversations/two/messages?limit=50')data=sent?[{messageId:'sent',senderSubjectId:'alice',content:'新消息',createdAt:'2026-01-01T00:00:00Z'}]:[];
    else if(u==='/api/conversations/two/messages'&&options.method==='POST'){sent=true;status=204;rows=[rows[1],rows[0]];}
    else if(u!=='/api/csrf')status=404;
    return {status,ok:status>=200&&status<300,redirected:false,headers:{get:()=> 'application/json'},json:async()=>data};};
  for(const match of html.matchAll(/<script src="([^"]+)" defer><\/script>/g))w.eval(fs.readFileSync(path.join(base,match[1].replace(/^\//,'')),'utf8'));
  const until=async(predicate,label)=>{for(let n=0;n<100;n++){if(predicate())return;await new Promise(r=>setTimeout(r,10));}throw Error('Timeout: '+label);};
  await until(()=>w.document.querySelectorAll('#conversations button').length===2,'initial conversations');
  return {dom,w,until,reads,draftRequests,releaseRead:()=>releaseRead(),loads:()=>loads,setRows:value=>{rows=value;},setWorkflowEnabled:value=>{workflowEnabled=value;},setWorkflowUnavailable:value=>{workflowUnavailable=value;},setReplyUnavailable:value=>{replyUnavailable=value;},replyChecks:()=>replyChecks,pickerChecks:()=>pickerChecks,contactChecks:()=>contactChecks,groupChecks:()=>groupChecks,setContactsStatus:value=>{contactsStatus=value;},setGroupStatus:value=>{groupStatus=value;},setDirectoryStatus:value=>{directoryStatus=value;},setContextStatus:value=>{contextStatus=value;},releasePicker:()=>releasePicker(),setPickerStatus:value=>{pickerStatus=value;},synchronize:()=>intervals.find(item=>item.ms===10000).fn(),setVisibility:value=>{visibility=value;w.document.dispatchEvent(new w.Event('visibilitychange'));}};
}

test('returning to the app refreshes the conversation list without waiting for the timer',async()=>{
  const f=await setup();try{
    const before=f.loads();f.setVisibility('hidden');
    f.setRows([{conversationId:'two',activityAt:'2026-01-02T00:00:00Z'},{conversationId:'one',activityAt:'2026-01-01T00:00:00Z'}]);
    await new Promise(r=>setTimeout(r,30));assert.equal(f.loads(),before);
    f.setVisibility('visible');
    await f.until(()=>f.w.document.querySelector('#conversations button')?.dataset.conversationId==='two','conversation order on return');
  }finally{f.dom.window.close();}
});

test('a temporary workflow capability failure recovers automatically while chatting',async()=>{
  const f=await setup({stallFirstRead:true,workflowEnabled:true,workflowUnavailable:true});try{
    f.w.document.querySelector('#conversations button[data-conversation-id="one"]').click();
    await f.until(()=>f.w.document.querySelector('#messages').textContent.includes('消息 one'),'conversation loaded');
    assert.equal(f.w.document.querySelector('#messages input[type=checkbox]'),null);
    f.setWorkflowUnavailable(false);f.synchronize();
    await f.until(()=>!!f.w.document.querySelector('#messages input[type=checkbox]'),'workflow capability recovered');
    assert.match(f.w.document.getElementById('messages').textContent,/消息 one/);
    f.releaseRead();await new Promise(resolve=>setTimeout(resolve,30));
  }finally{f.dom.window.close();}
});

test('reply controls recover automatically after a temporary capability failure',async()=>{
  const f=await setup({stallFirstRead:true,workflowEnabled:true,replyEnabled:true,replyUnavailable:true});try{
    f.w.document.querySelector('#conversations button[data-conversation-id="one"]').click();
    await f.until(()=>f.w.document.querySelector('#messages').textContent.includes('消息 one'),'conversation loaded');
    assert.equal(f.w.document.querySelector('.reply-action'),null);
    const checkbox=f.w.document.querySelector('#messages input[type=checkbox]');checkbox.focus();
    const messages=f.w.document.getElementById('messages');messages.scrollTop=75;
    f.setReplyUnavailable(false);f.synchronize();
    await f.until(()=>!!f.w.document.querySelector('.reply-action'),'reply capability recovered');
    assert.equal(messages.scrollTop,75);
    assert.equal(f.w.document.activeElement,f.w.document.querySelector('#messages input[type=checkbox]'));
    f.w.document.querySelector('.reply-action').click();
    assert.match(f.w.document.getElementById('reply-compose-content').textContent,/消息 one/);
    f.releaseRead();await new Promise(resolve=>setTimeout(resolve,30));
  }finally{f.dom.window.close();}
});

test('disabled reply capability does not poll repeatedly',async()=>{
  const f=await setup();try{
    await f.until(()=>f.replyChecks()>0,'reply capability checked');
    const checks=f.replyChecks();f.synchronize();await new Promise(resolve=>setTimeout(resolve,30));
    assert.equal(f.replyChecks(),checks);
  }finally{f.dom.window.close();}
});

test('the DevFlow picker and pending work item recover after a temporary failure',async()=>{
  const records=[{owner:'alice',ownerTenant:'team',origin:'https://devflow.test',tenant:'dev-team',project:'project',workItemId:'48ce90ea-6206-46a6-b00a-a2c7356a9046'},
    {owner:'bob',ownerTenant:'team',origin:'https://devflow.test',tenant:'other',project:'private',workItemId:'848ce90e-6206-46a6-b00a-a2c7356a9046'}];
  const f=await setup({pickerStatus:503,recoveryRecords:records});try{
    assert.equal(f.w.document.getElementById('direct-recovery').classList.contains('hidden'),true);
    f.setPickerStatus(200);f.synchronize();
    await f.until(()=>!f.w.document.getElementById('direct-recovery').classList.contains('hidden'),'pending work item restored');
    assert.equal(f.w.document.getElementById('open-devflow-picker').classList.contains('hidden'),false);
    assert.equal(f.w.document.getElementById('direct-recovery-select').options.length,1);
    assert.match(f.w.document.getElementById('direct-recovery-link').href,/48ce90ea-6206-46a6-b00a-a2c7356a9046/);
  }finally{f.dom.window.close();}
});

test('pending work item returns to its original discussion with a fresh permission check',async()=>{
  const record={owner:'alice',ownerTenant:'team',origin:'https://devflow.test',tenant:'dev-team',project:'project',workItemId:'48ce90ea-6206-46a6-b00a-a2c7356a9046',source:{conversation:'one',messageId:'message-one'}};
  for(const status of [200,403]){const f=await setup({pickerStatus:200,recoveryRecords:[record],stallFirstRead:true,contextStatus:status});try{
    await f.until(()=>!f.w.document.getElementById('direct-recovery').classList.contains('hidden'),'recovery shown');
    const button=f.w.document.getElementById('direct-recovery-source');assert.ok(button&&!button.classList.contains('hidden'));button.click();
    if(status===200)await f.until(()=>f.w.document.getElementById('messages').textContent.includes('原讨论'),'source opened');
    else await f.until(()=>f.w.document.getElementById('welcome-text').textContent.includes('无法访问'),'permission denied');
    if(f.reads.length)f.releaseRead();await new Promise(resolve=>setTimeout(resolve,60));
  }finally{f.dom.window.close();}}
});

test('reopens every selected discussion message only after authorization',async()=>{
  const record={owner:'alice',ownerTenant:'team',origin:'https://devflow.test',tenant:'dev-team',project:'project',workItemId:'48ce90ea-6206-46a6-b00a-a2c7356a9046',source:{conversation:'one',messageIds:['message-one','message-two']}};
  for(const status of [200,403]){const f=await setup({pickerStatus:200,recoveryRecords:[record],stallFirstRead:true,contextStatus:status,workflowEnabled:true});try{
    await f.until(()=>!f.w.document.getElementById('direct-recovery').classList.contains('hidden'),'recovery shown');
    f.w.document.getElementById('direct-recovery-source').click();
    if(status===200){await f.until(()=>f.w.document.querySelectorAll('#source-messages .source-message').length===2,'all source messages');assert.equal(f.w.document.getElementById('linked-source-title').textContent,'待核对的原讨论');assert.match(f.w.document.getElementById('source-messages').textContent,/讨论 message-one/);assert.match(f.w.document.getElementById('source-messages').textContent,/讨论 message-two/);
      const button=f.w.document.getElementById('source-recreate-draft');assert.ok(button&&!button.classList.contains('hidden'));button.click();
      await f.until(()=>!f.w.document.getElementById('draft').classList.contains('hidden'),'draft restored');
      assert.deepEqual(f.draftRequests[0].messageIds,['message-one','message-two']);
      await f.until(()=>!f.w.document.getElementById('open-api-handoff').classList.contains('hidden'),'handoff available');f.w.document.getElementById('open-api-handoff').click();
      await f.until(()=>!f.w.document.getElementById('open-api-handoff-link').classList.contains('hidden'),'recovery handoff created');
      assert.equal(f.w.document.getElementById('open-api-create').classList.contains('hidden'),true);
      assert.equal(new URL(f.w.document.getElementById('open-api-handoff-link').href).hash.includes('mode=link'),true);
      f.setContextStatus(403);f.synchronize();await f.until(()=>f.w.document.getElementById('linked-source').classList.contains('hidden')&&f.w.document.getElementById('draft').classList.contains('hidden'),'revoked source and draft cleared');
    }
    else{await f.until(()=>f.w.document.getElementById('notice').textContent.includes('无法查看'),'permission denied');assert.equal(f.w.document.querySelectorAll('#source-messages .source-message').length,0);}
    if(f.reads.length)f.releaseRead();await new Promise(resolve=>setTimeout(resolve,60));
  }finally{f.dom.window.close();}}
});

test('temporary source revalidation failure preserves the recovered draft',async()=>{
 const record={owner:'alice',ownerTenant:'team',origin:'https://devflow.test',tenant:'dev-team',project:'project',workItemId:'48ce90ea-6206-46a6-b00a-a2c7356a9046',source:{conversation:'one',messageIds:['message-one','message-two']}};
 const f=await setup({pickerStatus:200,recoveryRecords:[record],stallFirstRead:true,contextStatus:200,workflowEnabled:true});try{
  await f.until(()=>!f.w.document.getElementById('direct-recovery').classList.contains('hidden'),'recovery shown');f.w.document.getElementById('direct-recovery-source').click();
  await f.until(()=>!f.w.document.getElementById('source-recreate-draft').classList.contains('hidden'),'recovery action');f.w.document.getElementById('source-recreate-draft').click();
  await f.until(()=>!f.w.document.getElementById('draft').classList.contains('hidden'),'draft shown');f.w.document.getElementById('draft-text').value='员工正在整理';
  f.setContextStatus(503);f.synchronize();await f.until(()=>f.w.document.getElementById('linked-source').classList.contains('hidden'),'source temporarily unavailable');
  assert.equal(f.w.document.getElementById('draft').classList.contains('hidden'),false);assert.equal(f.w.document.getElementById('draft-text').value,'员工正在整理');
  if(f.reads.length)f.releaseRead();await new Promise(resolve=>setTimeout(resolve,60));
 }finally{f.dom.window.close();}
});

test('a slow capability check does not launch overlapping DevFlow requests',async()=>{
  const f=await setup({pickerStatus:200,holdPicker:true});try{
    await f.until(()=>f.pickerChecks()===1,'picker check in flight');
    f.synchronize();f.synchronize();await new Promise(resolve=>setTimeout(resolve,30));
    assert.equal(f.pickerChecks(),1);f.releasePicker();
    await f.until(()=>!f.w.document.getElementById('open-devflow-picker').classList.contains('hidden'),'picker available');
  }finally{f.dom.window.close();}
});

test('a disabled DevFlow integration does not poll repeatedly',async()=>{
  const f=await setup();try{
    await f.until(()=>f.pickerChecks()>0,'picker capability checked');
    const checks=f.pickerChecks();f.synchronize();await new Promise(resolve=>setTimeout(resolve,30));
    assert.equal(f.pickerChecks(),checks);
  }finally{f.dom.window.close();}
});

test('contact and group chat entry recover after connection failure',async()=>{
  const f=await setup({contactsStatus:503,groupStatus:503,directoryStatus:200,stallFirstRead:true});try{
    assert.equal(f.w.document.getElementById('open-contacts').classList.contains('hidden'),true);
    f.setContactsStatus(200);f.setGroupStatus(200);f.synchronize();
    await f.until(()=>!f.w.document.getElementById('open-contacts').classList.contains('hidden')&&!f.w.document.getElementById('open-group').classList.contains('hidden'),'chat entries recovered');
    f.w.document.getElementById('open-contacts').click();f.w.document.getElementById('contact-keyword').value='小李';
    f.w.document.getElementById('contact-search-form').dispatchEvent(new f.w.Event('submit',{bubbles:true,cancelable:true}));
    await f.until(()=>f.w.document.querySelector('#contact-results button'),'contact found');
    f.w.document.querySelector('#contact-results button').click();
    await f.until(()=>f.w.document.querySelector('#messages').textContent.includes('消息 one'),'direct conversation opened');
    f.releaseRead();f.w.document.getElementById('open-group').click();
    assert.equal(f.w.document.getElementById('group-panel').classList.contains('hidden'),false);
    await new Promise(resolve=>setTimeout(resolve,60));
  }finally{f.dom.window.close();}
});

test('disabled contact and group features do not continually poll',async()=>{
  const f=await setup();try{
    await f.until(()=>f.contactChecks()>0&&f.groupChecks()>0,'capability checks');
    await new Promise(resolve=>setTimeout(resolve,30));const before=[f.contactChecks(),f.groupChecks()];
    f.synchronize();await new Promise(resolve=>setTimeout(resolve,30));
    assert.deepEqual([f.contactChecks(),f.groupChecks()],before);
  }finally{f.dom.window.close();}
});

test('standalone chat hides unavailable work item selection while enabled workflow shows it',async()=>{
  for(const enabled of [false,true]){
    const f=await setup({stallFirstRead:true,workflowEnabled:enabled});try{
      f.w.document.querySelector('#conversations button[data-conversation-id="one"]').click();
      await f.until(()=>f.w.document.querySelector('#messages').textContent.includes('消息 one'),'conversation loaded');
      assert.equal(f.w.document.getElementById('draft-button').classList.contains('hidden'),!enabled);
      assert.equal(!!f.w.document.querySelector('#messages input[type=checkbox]'),enabled);
      f.releaseRead();await new Promise(resolve=>setTimeout(resolve,30));
    }finally{f.dom.window.close();}
  }
});

test('refresh can restore workflow controls without losing the open conversation',async()=>{
  const f=await setup({stallFirstRead:true});try{
    f.w.document.querySelector('#conversations button[data-conversation-id="one"]').click();
    await f.until(()=>f.w.document.querySelector('#messages').textContent.includes('消息 one'),'conversation loaded');
    assert.equal(f.w.document.querySelector('#messages input[type=checkbox]'),null);
    f.setWorkflowEnabled(true);f.w.document.getElementById('refresh').click();
    await f.until(()=>!!f.w.document.querySelector('#messages input[type=checkbox]'),'workflow controls restored');
    assert.equal(f.w.document.getElementById('draft-button').classList.contains('hidden'),false);
    assert.match(f.w.document.getElementById('messages').textContent,/消息 one/);
    f.releaseRead();await new Promise(resolve=>setTimeout(resolve,30));
  }finally{f.dom.window.close();}
});

test('switching conversations during an in-flight read records the newly opened conversation',async()=>{
  const f=await setup({stallFirstRead:true});try{
    f.w.document.querySelector('#conversations button[data-conversation-id="one"]').click();
    await f.until(()=>f.reads.length===1,'first read in flight');
    f.w.document.querySelector('#conversations button[data-conversation-id="two"]').click();
    await f.until(()=>f.w.document.querySelector('#messages').textContent.includes('消息 two'),'second conversation shown');
    assert.deepEqual(f.reads,['one']);f.releaseRead();
    await f.until(()=>f.reads.length===2,'second conversation read');
    assert.deepEqual(f.reads,['one','two']);
  }finally{f.dom.window.close();}
});

test('a queued read is not sent while the page is hidden',async()=>{
  const f=await setup({stallFirstRead:true});try{
    f.w.document.querySelector('#conversations button[data-conversation-id="one"]').click();
    await f.until(()=>f.reads.length===1,'first read in flight');
    f.w.document.querySelector('#conversations button[data-conversation-id="two"]').click();
    await f.until(()=>f.w.document.querySelector('#messages').textContent.includes('消息 two'),'second conversation shown');
    f.setVisibility('hidden');f.releaseRead();await new Promise(resolve=>setTimeout(resolve,50));
    assert.deepEqual(f.reads,['one']);f.setVisibility('visible');
    await f.until(()=>f.reads.length===2,'read resumes after return');
    assert.deepEqual(f.reads,['one','two']);
  }finally{f.dom.window.close();}
});

test('a successful send immediately moves the active conversation to its updated position',async()=>{
  const f=await setup();try{
    f.w.document.querySelector('#conversations button[data-conversation-id="two"]').click();
    await f.until(()=>!f.w.document.getElementById('chat').classList.contains('hidden'),'chat opened');
    f.w.document.getElementById('message-input').value='新消息';
    f.w.document.getElementById('composer').dispatchEvent(new f.w.Event('submit',{bubbles:true,cancelable:true}));
    await f.until(()=>f.w.document.querySelector('#messages').textContent.includes('新消息'),'message sent');
    await f.until(()=>f.w.document.querySelector('#conversations button')?.dataset.conversationId==='two','conversation order after send');
  }finally{f.dom.window.close();}
});
