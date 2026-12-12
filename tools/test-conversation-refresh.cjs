const {test}=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs'),path=require('node:path');
const {JSDOM}=require('jsdom');

async function setup({stallFirstRead=false,workflowEnabled=false,workflowUnavailable=false,replyEnabled=false,replyUnavailable=false,pickerStatus=404,recoveryRecords=[],holdPicker=false,contactsStatus=404,groupStatus=404,directoryStatus=404,contextStatus=200,mentionEnabled=false,mentionCount=0,conversationCheckStatus=200,replySendStatuses=[],holdGroupLabel=false,holdMentionCapability=false,holdAfter=false,initialSession={},initialLocal={},userSubject="alice",conversationStatus=200,grantStatus=200,grantCapabilityStatus=200,searchConversation='one'}={}){
  const base=path.join(__dirname,'../msgflow-app/src/main/resources/static');
  const html=fs.readFileSync(path.join(base,'index.html'),'utf8');
  const dom=new JSDOM(html,{url:'https://msgflow.test/',runScripts:'outside-only'}),w=dom.window;
  w.HTMLDialogElement.prototype.showModal=function(){this.open=true;};w.HTMLDialogElement.prototype.close=function(){this.open=false;this.dispatchEvent(new w.Event('close'));};
  for(const [key,value] of Object.entries(initialSession))w.sessionStorage.setItem(key,value);
  for(const [key,value] of Object.entries(initialLocal))w.localStorage.setItem(key,value);
  const intervals=[];w.setInterval=(fn,ms)=>{intervals.push({fn,ms});return 0};w.BroadcastChannel=class{postMessage(){}close(){}};
  let mentionItems=[{conversationId:'one',messageId:'message-one',senderSubjectId:'bob',content:'请查看',createdAt:'2026-01-01T00:00:00Z',read:false}];
  let rows=[{conversationId:'one',activityAt:'2026-01-01T00:00:00Z'},{conversationId:'two',activityAt:'2026-01-01T00:00:00Z'}],loads=0,visibility='visible',sent=false,releaseRead;
  let releaseGroupLabel;const groupLabelGate=new Promise(resolve=>{releaseGroupLabel=resolve;});
  let releaseMentionCapability;const mentionCapabilityGate=new Promise(resolve=>{releaseMentionCapability=resolve;});
  const reads=[];const draftRequests=[];const grantRequests=[];const replySends=[];let oneRows=null;let replyChecks=0,pickerChecks=0,contactChecks=0,groupChecks=0,releasePicker,releaseAfter;
  for(const r of recoveryRecords){const item={...r,ownerIssuer:'https://msgflow.local'},key='msgflow:direct-create:v2:'+encodeURIComponent(JSON.stringify([item.ownerIssuer,item.ownerTenant,item.owner,item.origin,item.tenant,item.project,item.workItemId]));w.localStorage.setItem(key,JSON.stringify(item));}
  Object.defineProperty(w.document,'visibilityState',{get:()=>visibility,configurable:true});
  w.fetch=async(url,options={})=>{const u=String(url);let status=200,data={};
    if(u==='/logout'&&options.method==='POST')status=204;
    else if(u==='/api/identity/me')data={subjectId:userSubject,tenantId:'team',issuer:'https://msgflow.local'};
    else if(u==='/api/workflow/capability'){if(workflowUnavailable)status=503;else data={available:workflowEnabled};}
    else if(u==='/api/mentions/capability'){if(holdMentionCapability)await mentionCapabilityGate;if(mentionEnabled)data={available:true};else status=404;}
    else if(u==='/api/mentions/unread-count')data={count:mentionCount};
    else if(u==='/api/mentions?limit=20'&&mentionEnabled)data=mentionItems;
    else if(u==='/api/group-conversations/one'&&mentionEnabled){if(holdGroupLabel)await groupLabelGate;data={conversationId:'one',name:'项目讨论'};}
    else if(u==='/api/message-replies/capability'){replyChecks++;if(replyUnavailable)status=503;else data={available:replyEnabled};}
    else if(/^\/api\/conversations\/(one|two)\/message-replies\/references$/.test(u))data=[];
    else if(u==='/api/devflow/open/capability'){pickerChecks++;if(holdPicker)await new Promise(resolve=>{releasePicker=resolve});status=pickerStatus;if(status===200)data={available:true,origin:'https://devflow.test'};}
    else if(u==='/api/contacts/capability'){contactChecks++;status=contactsStatus;if(status===200)data={available:true};}
    else if(u==='/api/directory/capability'){status=directoryStatus;if(status===200)data={manage:false};}
    else if(u==='/api/group-conversations/capability'){groupChecks++;status=groupStatus;if(status===200)data={available:true};}
    else if(u.startsWith('/api/contacts?'))data={items:[{subjectId:'bob',displayName:'小李',organization:'研发'}],nextCursor:null};
    else if(u==='/api/direct-conversations'&&options.method==='POST')data={conversationId:'one'};
    else if(u==='/api/conversations/recent?limit=50'){loads++;data=rows;}
    else if(u.startsWith('/api/messages/search?'))data=[{conversationId:searchConversation,messageId:'message-one',senderSubjectId:'bob',content:'原讨论',createdAt:'2026-01-01T00:00:00Z'}];
    else if(u==='/api/conversations/read-state/capability')data={available:stallFirstRead};
    else if(u==='/api/conversations/read-state/counts')data={one:1,two:1};
    else if(u==='/api/conversations/one/messages/details'){status=contextStatus;if(status===200)data=JSON.parse(options.body).messageIds.map(id=>({messageId:id,senderSubjectId:'bob',content:'讨论 '+id,createdAt:'2026-01-01T00:00:00Z'}));}
    else if(u==='/api/conversations/one/work-item-drafts'){draftRequests.push(JSON.parse(options.body));data={editableText:'整理的讨论',truncated:false};}
    else if(u==='/api/discussion-grants/capability'){status=grantCapabilityStatus;if(status===200)data={productOrigin:'https://devflow.test'};}
    else if(u==='/api/conversations/one/discussion-grants'){grantRequests.push(JSON.parse(options.body));status=grantStatus;data={};}
    else if(u==='/api/conversations/one/message-replies'&&options.method==='POST'){replySends.push(JSON.parse(options.body));status=replySendStatuses.shift()??200;}
    else if(u.startsWith('/api/conversations/one/messages/after?')){status=conversationCheckStatus;const q=new URL(u,'https://msgflow.test').searchParams,at=q.get('afterTime'),id=q.get('afterId');data=(oneRows||[]).filter(x=>x.createdAt>at||x.createdAt===at&&x.messageId>id).sort((a,b)=>a.createdAt.localeCompare(b.createdAt)||a.messageId.localeCompare(b.messageId)).slice(0,Number(q.get('limit'))).reverse();if(holdAfter)await new Promise(resolve=>{releaseAfter=resolve});}
    else if(u==='/api/conversations/one/messages?limit=1'){status=conversationCheckStatus;data=[{messageId:'message-one',senderSubjectId:'bob',content:'消息 one',createdAt:'2026-01-01T00:00:00Z'}];}
    else if(u==='/api/conversations/two/messages?limit=1')data=[];
    else if(/^\/api\/conversations\/(one|two)\/messages\/message-one\/context$/.test(u)){status=contextStatus;if(status===200)data={items:[{messageId:'message-one',senderSubjectId:'bob',content:'原讨论',createdAt:'2026-01-01T00:00:00Z'}],hasOlder:false,hasNewer:false};}
    else if(stallFirstRead&&u==='/api/conversations/read-state/one/read'){reads.push('one');await new Promise(resolve=>{releaseRead=resolve;});status=204;}
    else if(stallFirstRead&&u==='/api/conversations/read-state/two/read'){reads.push('two');status=204;}
    else if(stallFirstRead&&/^\/api\/conversations\/(one|two)\/messages\?limit=50$/.test(u)){const id=u.includes('/one/')?'one':'two';if(id==='one')status=conversationStatus;data=id==='one'&&oneRows?oneRows:[{messageId:'message-'+id,senderSubjectId:'bob',content:'消息 '+id,createdAt:'2026-01-01T00:00:00Z'}];}
    else if(u==='/api/conversations/two/messages?limit=50')data=sent?[{messageId:'sent',senderSubjectId:'alice',content:'新消息',createdAt:'2026-01-01T00:00:00Z'}]:[];
    else if(u==='/api/conversations/two/messages'&&options.method==='POST'){sent=true;status=204;rows=[rows[1],rows[0]];}
    else if(u!=='/api/csrf')status=404;
    return {status,ok:status>=200&&status<300,redirected:false,headers:{get:()=> 'application/json'},json:async()=>data};};
  for(const match of html.matchAll(/<script src="([^"]+)" defer><\/script>/g))w.eval(fs.readFileSync(path.join(base,match[1].replace(/^\//,'')),'utf8'));
  const until=async(predicate,label)=>{for(let n=0;n<100;n++){if(predicate())return;await new Promise(r=>setTimeout(r,10));}throw Error('Timeout: '+label);};
  await until(()=>w.document.querySelectorAll('#conversations button').length===2,'initial conversations');
  return {dom,w,until,reads,draftRequests,grantRequests,replySends,setOneRows:value=>{oneRows=value;},releaseGroupLabel,releaseMentionCapability,releaseRead:()=>releaseRead(),loads:()=>loads,setRows:value=>{rows=value;},setMentionCount:value=>{mentionCount=value;},setMentionItems:value=>{mentionItems=value;},setWorkflowEnabled:value=>{workflowEnabled=value;},setWorkflowUnavailable:value=>{workflowUnavailable=value;},setReplyUnavailable:value=>{replyUnavailable=value;},replyChecks:()=>replyChecks,pickerChecks:()=>pickerChecks,contactChecks:()=>contactChecks,groupChecks:()=>groupChecks,setContactsStatus:value=>{contactsStatus=value;},setGroupStatus:value=>{groupStatus=value;},setDirectoryStatus:value=>{directoryStatus=value;},setContextStatus:value=>{contextStatus=value;},setConversationCheckStatus:value=>{conversationCheckStatus=value;},setGrantCapabilityStatus:value=>{grantCapabilityStatus=value;},afterHeld:()=>!!releaseAfter,releaseAfter:()=>releaseAfter(),releasePicker:()=>releasePicker(),setPickerStatus:value=>{pickerStatus=value;},synchronize:()=>intervals.find(item=>item.ms===10000).fn(),setVisibility:value=>{visibility=value;w.document.dispatchEvent(new w.Event('visibilitychange'));}};
}

test('searching discussion context preserves the work draft and allows returning to it',async()=>{
 const f=await setup({stallFirstRead:true,workflowEnabled:true});try{
  const d=f.w.document;d.querySelector('#conversations button[data-conversation-id="one"]').click();await f.until(()=>d.querySelector('#messages input[type=checkbox]'),'selection');d.querySelector('#messages input[type=checkbox]').click();d.querySelector('#draft-button').click();await f.until(()=>!d.querySelector('#draft').classList.contains('hidden'),'draft');
  const text=d.querySelector('#draft-text');text.value='正在整理的业务上下文';text.dispatchEvent(new f.w.Event('input',{bubbles:true}));d.querySelector('#open-message-search').click();assert.equal(d.querySelector('#message-search').classList.contains('hidden'),false);d.querySelector('#message-search-keyword').value='讨论';d.querySelector('#message-search-form').dispatchEvent(new f.w.Event('submit',{bubbles:true,cancelable:true}));await f.until(()=>d.querySelector('#message-search-results button'),'search result');d.querySelector('#message-search-results button').click();await f.until(()=>d.querySelector('#messages .context-target')?.textContent.includes('原讨论'),'context');assert.equal(d.querySelector('#draft').classList.contains('hidden'),true);assert.equal(d.querySelector('#resume-work-draft').classList.contains('hidden'),false);d.querySelector('#resume-work-draft').click();await f.until(()=>!d.querySelector('#draft').classList.contains('hidden')&&text.value==='正在整理的业务上下文','draft restored');await f.until(()=>!d.querySelector('#open-api-handoff').classList.contains('hidden'),'handoff');d.querySelector('#open-api-handoff').click();await f.until(()=>f.grantRequests.length===1,'grant');assert.deepEqual(f.grantRequests[0].messageIds,['message-one']);assert.equal(f.grantRequests[0].text,'正在整理的业务上下文');f.releaseRead();await new Promise(r=>setTimeout(r,60));
 }finally{f.dom.window.close();}
});

test('cross-conversation search keeps the draft and retries source authorization before restoring',async()=>{
 const f=await setup({stallFirstRead:true,workflowEnabled:true,searchConversation:'two'});try{
  const d=f.w.document;d.querySelector('#conversations button[data-conversation-id="one"]').click();await f.until(()=>d.querySelector('#messages input[type=checkbox]'),'selection');d.querySelector('#messages input[type=checkbox]').click();d.querySelector('#draft-button').click();await f.until(()=>!d.querySelector('#draft').classList.contains('hidden'),'draft');d.querySelector('#draft-text').value='跨会话整理';d.querySelector('#open-message-search').click();d.querySelector('#message-search-keyword').value='讨论';d.querySelector('#message-search-form').dispatchEvent(new f.w.Event('submit',{bubbles:true,cancelable:true}));await f.until(()=>d.querySelector('#message-search-results button'),'result');d.querySelector('#message-search-results button').click();await f.until(()=>d.querySelector('#current').textContent.includes('two')&&d.querySelector('#messages .context-target'),'other discussion');
  f.setContextStatus(503);d.querySelector('#resume-work-draft').click();await f.until(()=>d.querySelector('#notice').textContent.includes('无法核验工作项草稿'),'temporary failure');assert.equal(d.querySelector('#draft').classList.contains('hidden'),true);assert.equal(d.querySelector('#resume-work-draft').classList.contains('hidden'),false);f.setContextStatus(200);d.querySelector('#resume-work-draft').click();await f.until(()=>!d.querySelector('#draft').classList.contains('hidden')&&d.querySelector('#draft-text').value==='跨会话整理','draft restored');assert.equal(d.querySelector('#resume-work-draft').classList.contains('hidden'),true);f.releaseRead();await new Promise(r=>setTimeout(r,60));
 }finally{f.dom.window.close();}
});

test('search return does not reveal a work draft after source access is revoked',async()=>{
 const f=await setup({stallFirstRead:true,workflowEnabled:true,searchConversation:'two'});try{
  const d=f.w.document;d.querySelector('#conversations button[data-conversation-id="one"]').click();await f.until(()=>d.querySelector('#messages input[type=checkbox]'),'selection');d.querySelector('#messages input[type=checkbox]').click();d.querySelector('#draft-button').click();await f.until(()=>!d.querySelector('#draft').classList.contains('hidden'),'draft');d.querySelector('#draft-text').value='不能泄露的内容';d.querySelector('#open-message-search').click();d.querySelector('#message-search-keyword').value='讨论';d.querySelector('#message-search-form').dispatchEvent(new f.w.Event('submit',{bubbles:true,cancelable:true}));await f.until(()=>d.querySelector('#message-search-results button'),'result');d.querySelector('#message-search-results button').click();await f.until(()=>d.querySelector('#current').textContent.includes('two')&&d.querySelector('#messages .context-target'),'other discussion');f.setContextStatus(404);d.querySelector('#resume-work-draft').click();await f.until(()=>d.querySelector('#notice').textContent.includes('未恢复工作项草稿'),'access denied');assert.equal(d.querySelector('#draft').classList.contains('hidden'),true);assert.equal(d.querySelector('#draft-text').value,'');assert.equal(d.querySelector('#resume-work-draft').classList.contains('hidden'),true);f.releaseRead();await new Promise(r=>setTimeout(r,60));
 }finally{f.dom.window.close();}
});

test('search leaves an edited draft open if browser storage cannot save it',async()=>{
 const f=await setup({stallFirstRead:true,workflowEnabled:true});try{const d=f.w.document;d.querySelector('#conversations button[data-conversation-id="one"]').click();await f.until(()=>d.querySelector('#messages input[type=checkbox]'),'selection');d.querySelector('#messages input[type=checkbox]').click();d.querySelector('#draft-button').click();await f.until(()=>!d.querySelector('#draft').classList.contains('hidden'),'draft');d.querySelector('#draft-text').value='仍在编辑的内容';const storage=f.w.sessionStorage;Object.defineProperty(f.w,'sessionStorage',{get:()=>({getItem:storage.getItem.bind(storage),setItem:()=>{throw Error('blocked')},removeItem:()=>{throw Error('blocked')}}),configurable:true});d.querySelector('#open-message-search').click();assert.equal(d.querySelector('#message-search').classList.contains('hidden'),true);assert.equal(d.querySelector('#draft').classList.contains('hidden'),false);assert.equal(d.querySelector('#draft-text').value,'仍在编辑的内容');assert.match(d.querySelector('#notice').textContent,/无法保存/);f.releaseRead();await new Promise(r=>setTimeout(r,60));}finally{f.dom.window.close();}
});

test('handoff rechecks the conversation after a not found response and hides revoked content',async()=>{
 const f=await setup({stallFirstRead:true,workflowEnabled:true,grantStatus:404,conversationCheckStatus:404});try{const d=f.w.document;d.querySelector('#conversations button[data-conversation-id="one"]').click();await f.until(()=>d.querySelector('#messages input[type=checkbox]'),'selection');d.querySelector('#messages input[type=checkbox]').click();d.querySelector('#draft-button').click();await f.until(()=>!d.querySelector('#open-api-handoff').classList.contains('hidden'),'handoff');d.querySelector('#open-api-handoff').click();await f.until(()=>d.querySelector('#welcome-text').textContent.includes('无法访问该会话'),'revoked conversation');assert.equal(d.querySelector('#chat').classList.contains('hidden'),true);assert.equal(d.querySelector('#draft').classList.contains('hidden'),true);assert.equal(d.querySelector('#draft-text').value,'');assert.equal(d.querySelector('#open-api-handoff-link').classList.contains('hidden'),true);f.releaseRead();await new Promise(r=>setTimeout(r,60));}finally{f.dom.window.close();}
});

test('handoff retains its original request if the conversation remains accessible',async()=>{
 const f=await setup({stallFirstRead:true,workflowEnabled:true,grantStatus:404});try{const d=f.w.document;d.querySelector('#conversations button[data-conversation-id="one"]').click();await f.until(()=>d.querySelector('#messages input[type=checkbox]'),'selection');d.querySelector('#messages input[type=checkbox]').click();d.querySelector('#draft-button').click();await f.until(()=>!d.querySelector('#open-api-handoff').classList.contains('hidden'),'handoff');d.querySelector('#draft-text').value='仍需整理';d.querySelector('#open-api-handoff').click();await f.until(()=>d.querySelector('#handoff-status').textContent.includes('原讨论'),'rechecked handoff');assert.equal(d.querySelector('#draft').classList.contains('hidden'),false);assert.equal(d.querySelector('#draft-text').value,'仍需整理');assert.equal(d.querySelector('#draft-text').disabled,true);assert.equal(d.querySelector('#open-api-handoff-link').classList.contains('hidden'),true);d.querySelector('#open-api-handoff').click();await f.until(()=>f.grantRequests.length===2,'same retry');assert.deepEqual(f.grantRequests[1],f.grantRequests[0]);f.releaseRead();await new Promise(r=>setTimeout(r,60));}finally{f.dom.window.close();}
});

test('handoff hides the draft when its selected messages are no longer visible but the conversation remains accessible',async()=>{
 const f=await setup({stallFirstRead:true,workflowEnabled:true,grantStatus:404});try{const d=f.w.document;d.querySelector('#conversations button[data-conversation-id="one"]').click();await f.until(()=>d.querySelector('#messages input[type=checkbox]'),'selection');d.querySelector('#messages input[type=checkbox]').click();d.querySelector('#draft-button').click();await f.until(()=>!d.querySelector('#open-api-handoff').classList.contains('hidden'),'handoff');f.setContextStatus(404);d.querySelector('#open-api-handoff').click();await f.until(()=>d.querySelector('#notice').textContent.includes('原讨论不可查看'),'source unavailable');assert.equal(d.querySelector('#chat').classList.contains('hidden'),false);assert.equal(d.querySelector('#draft').classList.contains('hidden'),true);assert.equal(d.querySelector('#draft-text').value,'');assert.equal(Object.values(f.w.sessionStorage).some(v=>String(v).includes('整理的讨论')),false);f.releaseRead();await new Promise(r=>setTimeout(r,60));}finally{f.dom.window.close();}
});

test('handoff keeps the draft hidden until a temporarily unavailable source is rechecked',async()=>{
 const f=await setup({stallFirstRead:true,workflowEnabled:true,grantStatus:404});try{const d=f.w.document;d.querySelector('#conversations button[data-conversation-id="one"]').click();await f.until(()=>d.querySelector('#messages input[type=checkbox]'),'selection');d.querySelector('#messages input[type=checkbox]').click();d.querySelector('#draft-button').click();await f.until(()=>!d.querySelector('#open-api-handoff').classList.contains('hidden'),'handoff');f.setContextStatus(503);d.querySelector('#open-api-handoff').click();await f.until(()=>d.querySelector('#welcome-text').textContent.includes('暂时无法确认'),'checking source');assert.equal(d.querySelector('#draft').classList.contains('hidden'),true);f.setContextStatus(200);f.synchronize();await f.until(()=>!d.querySelector('#draft').classList.contains('hidden')&&d.querySelector('#handoff-status').textContent.includes('原讨论'),'source restored');f.releaseRead();await new Promise(r=>setTimeout(r,60));}finally{f.dom.window.close();}
});

test('handoff does not discard a draft when a source check returns an ambiguous 403',async()=>{
 const f=await setup({stallFirstRead:true,workflowEnabled:true,grantStatus:404});try{const d=f.w.document;d.querySelector('#conversations button[data-conversation-id="one"]').click();await f.until(()=>d.querySelector('#messages input[type=checkbox]'),'selection');d.querySelector('#messages input[type=checkbox]').click();d.querySelector('#draft-button').click();await f.until(()=>!d.querySelector('#open-api-handoff').classList.contains('hidden'),'handoff');d.querySelector('#draft-text').value='需要保留的整理';f.setContextStatus(403);d.querySelector('#open-api-handoff').click();await f.until(()=>d.querySelector('#welcome-text').textContent.includes('暂时无法确认'),'ambiguous failure');assert.equal(d.querySelector('#draft').classList.contains('hidden'),true);f.setContextStatus(200);f.synchronize();await f.until(()=>!d.querySelector('#draft').classList.contains('hidden')&&d.querySelector('#draft-text').value==='需要保留的整理','draft restored after source check');f.releaseRead();await new Promise(r=>setTimeout(r,60));}finally{f.dom.window.close();}
});

test('late message refresh cannot restore content after handoff source access is revoked',async()=>{
 const f=await setup({stallFirstRead:true,workflowEnabled:true,grantStatus:404,holdAfter:true});try{const d=f.w.document;d.querySelector('#conversations button[data-conversation-id="one"]').click();await f.until(()=>d.querySelector('#messages input[type=checkbox]'),'selection');d.querySelector('#messages input[type=checkbox]').click();d.querySelector('#draft-button').click();await f.until(()=>!d.querySelector('#open-api-handoff').classList.contains('hidden'),'handoff');f.setOneRows([{messageId:'late',senderSubjectId:'bob',content:'已失权的迟到消息',createdAt:'2026-01-02T00:00:00Z'},{messageId:'message-one',senderSubjectId:'bob',content:'消息 one',createdAt:'2026-01-01T00:00:00Z'}]);d.querySelector('#refresh').click();await f.until(()=>f.afterHeld(),'held refresh');f.setOneRows([{messageId:'visible',senderSubjectId:'bob',content:'仍可查看的新消息',createdAt:'2026-01-03T00:00:00Z'}]);f.setContextStatus(404);d.querySelector('#open-api-handoff').click();await f.until(()=>d.querySelector('#notice').textContent.includes('原讨论不可查看'),'source unavailable');f.releaseAfter();await new Promise(r=>setTimeout(r,100));assert.doesNotMatch(d.querySelector('#messages').textContent,/已失权的迟到消息/);f.releaseRead();await new Promise(r=>setTimeout(r,60));}finally{f.dom.window.close();}
});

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

test('mention unread count updates and clears when the employee returns',async()=>{const f=await setup({mentionEnabled:true,mentionCount:2});try{await f.until(()=>f.w.document.querySelector('#open-mentions').textContent.includes('2'),'mention count');f.setMentionCount(0);f.synchronize();await f.until(()=>f.w.document.querySelector('#open-mentions').textContent==='@我','mention count clears');}finally{f.dom.window.close();}});

test('synchronizing an open mention inbox preserves the selected entry and focus',async()=>{const f=await setup({mentionEnabled:true,mentionCount:1});try{await f.until(()=>!f.w.document.querySelector('#open-mentions').classList.contains('hidden'),'mention capability');f.w.document.querySelector('#open-mentions').click();await f.until(()=>f.w.document.querySelector('#mention-inbox-results button'),'mention entry');const b=f.w.document.querySelector('#mention-inbox-results button');b.focus();f.synchronize();await new Promise(r=>setTimeout(r,80));assert.equal(f.w.document.querySelector('#mention-inbox-results button'),b);assert.equal(f.w.document.activeElement,b);}finally{f.dom.window.close();}});

test('an open mention inbox hides stale content when access changes',async()=>{const f=await setup({mentionEnabled:true,mentionCount:1});try{await f.until(()=>!f.w.document.querySelector('#open-mentions').classList.contains('hidden'),'mention capability');f.w.document.querySelector('#open-mentions').click();await f.until(()=>f.w.document.querySelector('#mention-inbox-results').textContent.includes('请查看'),'mention entry');f.setMentionItems([]);f.synchronize();await f.until(()=>!f.w.document.querySelector('#mention-inbox-results').textContent.includes('请查看'),'revoked content removed');assert.match(f.w.document.querySelector('#mention-inbox-status').textContent,/权限已变化/);}finally{f.dom.window.close();}});
test('draft explains the visibility of copied content and original discussion before handoff',async()=>{const f=await setup({stallFirstRead:true,workflowEnabled:true});try{f.w.document.querySelector('#conversations button[data-conversation-id="one"]').click();await f.until(()=>f.w.document.querySelector('#messages input[type=checkbox]'),'message selection');f.w.document.querySelector('#messages input[type=checkbox]').click();f.w.document.querySelector('#draft-button').click();await f.until(()=>!f.w.document.querySelector('#draft').classList.contains('hidden'),'draft shown');const text=f.w.document.querySelector('#draft-visibility')?.textContent||'';assert.match(text,/DevFlow/);assert.match(text,/项目权限/);assert.match(text,/会话权限/);f.releaseRead();await new Promise(resolve=>setTimeout(resolve,100));}finally{f.dom.window.close();}});


test('an unavailable mention target does not close an accessible conversation or erase an unsent message',async()=>{
 const f=await setup({mentionEnabled:true,stallFirstRead:true,contextStatus:404});try{
  f.w.document.querySelector('#conversations button[data-conversation-id="one"]').click();
  await f.until(()=>f.w.document.querySelector('#messages').textContent.includes('消息 one'),'conversation loaded');
  f.w.document.querySelector('#message-input').value='尚未发送的内容';
  f.w.document.querySelector('#open-mentions').click();
  await f.until(()=>f.w.document.querySelector('#mention-inbox-results button'),'mention entry');
  f.w.document.querySelector('#mention-inbox-results button').click();
  await f.until(()=>f.w.document.querySelector('#notice').textContent.includes('消息'),'unavailable message notice');
  assert.equal(f.w.document.querySelector('#message-input').value,'尚未发送的内容');
  assert.equal(f.w.document.querySelector('#chat').classList.contains('hidden'),false);
  f.releaseRead();await new Promise(r=>setTimeout(r,100));
 }finally{f.dom.window.close();}
});


test('an unavailable mention target still closes the conversation when membership is revoked',async()=>{
 const f=await setup({mentionEnabled:true,stallFirstRead:true,contextStatus:404,conversationCheckStatus:404});try{
  f.w.document.querySelector('#conversations button[data-conversation-id="one"]').click();
  await f.until(()=>f.w.document.querySelector('#messages').textContent.includes('消息 one'),'conversation loaded');
  f.w.document.querySelector('#open-mentions').click();
  await f.until(()=>f.w.document.querySelector('#mention-inbox-results button'),'mention entry');
  f.w.document.querySelector('#mention-inbox-results button').click();
  await f.until(()=>f.w.document.querySelector('#welcome-text').textContent.includes('无法访问'),'access revoked');
  assert.equal(f.w.document.querySelector('#chat').classList.contains('hidden'),true);
  assert.equal(f.w.document.querySelector('#messages').textContent.includes('消息 one'),false);
  f.releaseRead();await new Promise(r=>setTimeout(r,100));
 }finally{f.dom.window.close();}
});


test('an uncertain reply remains locked with its original target and id when a retry cannot see the target',async()=>{
 const f=await setup({stallFirstRead:true,replyEnabled:true,replySendStatuses:[503,404,200]});try{
  f.w.document.querySelector('#conversations button[data-conversation-id="one"]').click();
  await f.until(()=>!!f.w.document.querySelector('.reply-action'),'reply available');
  f.w.document.querySelector('.reply-action').click();
  f.w.document.querySelector('#message-input').value='业务回复';
  f.w.document.querySelector('#composer').requestSubmit();
  await f.until(()=>f.w.document.querySelector('#send').textContent==='重试发送','first result uncertain');
  f.w.document.querySelector('#composer').requestSubmit();
  await f.until(()=>f.replySends.length===2&&!f.w.document.querySelector('#send').disabled,'retry completed');
  assert.equal(f.w.document.querySelector('#message-input').readOnly,true);
  assert.equal(f.w.document.querySelector('#send').textContent,'重试发送');
  assert.equal(f.w.document.querySelector('#reply-compose').classList.contains('hidden'),false);
  assert.equal(f.w.document.querySelector('#discard-send').classList.contains('hidden'),false);
  f.w.document.querySelector('#composer').requestSubmit();
  await f.until(()=>f.replySends.length===3,'original reply retried');
  assert.deepEqual(f.replySends[0],f.replySends[1]);
  assert.deepEqual(f.replySends[1],f.replySends[2]);
  f.releaseRead();await new Promise(r=>setTimeout(r,100));
 }finally{f.dom.window.close();}
});


test('revealing the group mention control does not pull an employee away from earlier messages',async()=>{
 const f=await setup({stallFirstRead:true,contactsStatus:200,mentionEnabled:true,holdGroupLabel:true});try{
  await f.until(()=>f.contactChecks()>0&&!f.w.document.querySelector('#open-mentions').classList.contains('hidden'),'capabilities');
  const box=f.w.document.querySelector('#messages');let top=0;
  Object.defineProperties(box,{scrollHeight:{get:()=>800},clientHeight:{get:()=>f.w.document.querySelector('#select-mentions').classList.contains('hidden')?200:160},scrollTop:{get:()=>top,set:value=>{top=Math.min(value,800-(f.w.document.querySelector('#select-mentions').classList.contains('hidden')?200:160));},configurable:true}});
  f.w.document.querySelector('#conversations button[data-conversation-id="one"]').click();
  await f.until(()=>box.textContent.includes('消息 one'),'conversation loaded');
  box.scrollTop=100;f.releaseGroupLabel();
  await f.until(()=>!f.w.document.querySelector('#select-mentions').classList.contains('hidden'),'group mention control');
  assert.equal(box.scrollTop,100);
  f.releaseRead();await new Promise(r=>setTimeout(r,100));
 }finally{f.dom.window.close();}
});


test('late mention capability keeps the latest message visible when the composer grows',async()=>{
 const f=await setup({stallFirstRead:true,contactsStatus:200,mentionEnabled:true,holdMentionCapability:true});try{
  await f.until(()=>f.contactChecks()>0,'contacts capability');
  const box=f.w.document.querySelector('#messages');let top=0;
  Object.defineProperties(box,{scrollHeight:{get:()=>800},clientHeight:{get:()=>f.w.document.querySelector('#select-mentions').classList.contains('hidden')?200:160},scrollTop:{get:()=>top,set:value=>{top=Math.min(value,800-(f.w.document.querySelector('#select-mentions').classList.contains('hidden')?200:160));},configurable:true}});
  f.w.document.querySelector('#conversations button[data-conversation-id="one"]').click();
  await f.until(()=>box.textContent.includes('消息 one')&&!f.w.document.querySelector('#manage-group').classList.contains('hidden'),'group loaded');
  assert.equal(box.scrollTop,600);f.releaseMentionCapability();
  await f.until(()=>!f.w.document.querySelector('#select-mentions').classList.contains('hidden'),'mention capability available');
  assert.equal(box.scrollTop,640);
  f.releaseRead();await new Promise(r=>setTimeout(r,100));
 }finally{f.dom.window.close();}
});


test('unsent conversation text survives refreshing the same tab after permissions are rechecked',async()=>{
 const first=await setup({stallFirstRead:true});let saved;try{
  first.w.document.querySelector('#conversations button[data-conversation-id="one"]').click();
  await first.until(()=>first.w.document.querySelector('#messages').textContent.includes('消息 one'),'conversation loaded');
  const input=first.w.document.querySelector('#message-input');input.value='刷新后保留的讨论草稿';input.dispatchEvent(new first.w.Event('input',{bubbles:true}));
  saved=Object.fromEntries(Object.keys(first.w.sessionStorage).map(key=>[key,first.w.sessionStorage.getItem(key)]));
  first.releaseRead();await new Promise(r=>setTimeout(r,100));
 }finally{first.dom.window.close();}
 const second=await setup({stallFirstRead:true,initialSession:saved});try{
  second.w.document.querySelector('#conversations button[data-conversation-id="one"]').click();
  await second.until(()=>second.w.document.querySelector('#message-input').value==='刷新后保留的讨论草稿','draft restored after refresh');
  assert.equal(second.w.document.querySelector('#message-input').readOnly,false);
  second.releaseRead();await new Promise(r=>setTimeout(r,100));
 }finally{second.dom.window.close();}
});


test('stored drafts stay isolated from a different account',async()=>{
 const first=await setup({stallFirstRead:true});let saved;try{
  first.w.document.querySelector('#conversations button[data-conversation-id="one"]').click();await first.until(()=>first.w.document.querySelector('#messages').textContent.includes('消息 one'),'conversation');
  const input=first.w.document.querySelector('#message-input');input.value='仅本人草稿';input.dispatchEvent(new first.w.Event('input',{bubbles:true}));saved=Object.fromEntries(Object.keys(first.w.sessionStorage).map(k=>[k,first.w.sessionStorage.getItem(k)]));first.releaseRead();await new Promise(r=>setTimeout(r,100));
 }finally{first.dom.window.close();}
 const second=await setup({stallFirstRead:true,initialSession:saved,userSubject:'bob'});try{second.w.document.querySelector('#conversations button[data-conversation-id="one"]').click();await second.until(()=>second.w.document.querySelector('#messages').textContent.includes('消息 one'),'other account conversation');assert.equal(second.w.document.querySelector('#message-input').value,'');second.releaseRead();await new Promise(r=>setTimeout(r,100));}finally{second.dom.window.close();}
});

test('a revoked conversation does not restore its stored draft',async()=>{
 const first=await setup({stallFirstRead:true});let saved;try{first.w.document.querySelector('#conversations button[data-conversation-id="one"]').click();await first.until(()=>first.w.document.querySelector('#messages').textContent.includes('消息 one'),'conversation');const input=first.w.document.querySelector('#message-input');input.value='不可访问会话的草稿';input.dispatchEvent(new first.w.Event('input',{bubbles:true}));saved=Object.fromEntries(Object.keys(first.w.sessionStorage).map(k=>[k,first.w.sessionStorage.getItem(k)]));first.releaseRead();await new Promise(r=>setTimeout(r,100));}finally{first.dom.window.close();}
 const second=await setup({stallFirstRead:true,initialSession:saved,conversationStatus:404});try{second.w.document.querySelector('#conversations button[data-conversation-id="one"]').click();await second.until(()=>second.w.document.querySelector('#welcome-text').textContent.includes('无法访问'),'access denied');assert.equal(second.w.document.querySelector('#message-input').value,'');assert.equal(Object.values(second.w.sessionStorage).some(v=>String(v).includes('不可访问会话的草稿')),false);}finally{second.dom.window.close();}
});

test('an uncertain send does not restore the message as an unsent draft',async()=>{
 const f=await setup({stallFirstRead:true,replyEnabled:true,replySendStatuses:[503]});try{f.w.document.querySelector('#conversations button[data-conversation-id="one"]').click();await f.until(()=>!!f.w.document.querySelector('.reply-action'),'reply');f.w.document.querySelector('.reply-action').click();const input=f.w.document.querySelector('#message-input');input.value='发送结果未知';input.dispatchEvent(new f.w.Event('input',{bubbles:true}));f.w.document.querySelector('#composer').requestSubmit();await f.until(()=>f.w.document.querySelector('#send').textContent==='重试发送','uncertain send');assert.equal(Object.values(f.w.sessionStorage).some(v=>String(v).includes('发送结果未知')),false);f.releaseRead();await new Promise(r=>setTimeout(r,100));}finally{f.dom.window.close();}
});


test('explicit logout removes drafts from the tab',async()=>{
 const f=await setup({stallFirstRead:true});try{f.w.document.cookie='XSRF-TOKEN=test';f.w.confirm=()=>true;f.w.document.querySelector('#conversations button[data-conversation-id="one"]').click();await f.until(()=>f.w.document.querySelector('#messages').textContent.includes('消息 one'),'conversation');const input=f.w.document.querySelector('#message-input');input.value='退出后应清除';input.dispatchEvent(new f.w.Event('input',{bubbles:true}));assert.equal(Object.keys(f.w.sessionStorage).some(k=>k.startsWith('msgflow:tab-drafts:')),true);f.w.document.querySelector('#logout').click();await f.until(()=>f.w.document.querySelector('#account').textContent==='未连接','logout');assert.equal(Object.keys(f.w.sessionStorage).some(k=>k.startsWith('msgflow:tab-drafts:')),false);f.releaseRead();await new Promise(r=>setTimeout(r,100));}finally{f.dom.window.close();}
});


test('reply target is rechecked before a refreshed draft can be sent',async()=>{
 const first=await setup({stallFirstRead:true,replyEnabled:true});let saved;try{first.w.document.querySelector('#conversations button[data-conversation-id="one"]').click();await first.until(()=>!!first.w.document.querySelector('.reply-action'),'reply action');first.w.document.querySelector('.reply-action').click();const input=first.w.document.querySelector('#message-input');input.value='需要回复';input.dispatchEvent(new first.w.Event('input',{bubbles:true}));saved=Object.fromEntries(Object.keys(first.w.sessionStorage).map(k=>[k,first.w.sessionStorage.getItem(k)]));first.releaseRead();await new Promise(r=>setTimeout(r,100));}finally{first.dom.window.close();}
 const second=await setup({stallFirstRead:true,replyEnabled:true,initialSession:saved});try{second.w.document.querySelector('#conversations button[data-conversation-id="one"]').click();await second.until(()=>second.w.document.querySelector('#reply-compose-content').textContent.includes('讨论 message-one'),'reply rechecked');assert.equal(second.w.document.querySelector('#message-input').value,'需要回复');assert.equal(second.w.document.querySelector('#send').disabled,false);second.releaseRead();await new Promise(r=>setTimeout(r,100));}finally{second.dom.window.close();}
});

test('storage failure keeps editable text in the page and tells the employee',async()=>{
 const f=await setup({stallFirstRead:true});try{f.w.document.querySelector('#conversations button[data-conversation-id="one"]').click();await f.until(()=>f.w.document.querySelector('#messages').textContent.includes('消息 one'),'conversation');Object.defineProperty(f.w,'sessionStorage',{get:()=>{throw Error('blocked')},configurable:true});const input=f.w.document.querySelector('#message-input');input.value='本页草稿';input.dispatchEvent(new f.w.Event('input',{bubbles:true}));assert.equal(input.value,'本页草稿');assert.match(f.w.document.querySelector('#compose-status').textContent,/仅保留在当前页面/);f.releaseRead();await new Promise(r=>setTimeout(r,100));}finally{f.dom.window.close();}
});


test('a pending send prevents stale stored text from returning as a new draft',async()=>{
 const first=await setup({stallFirstRead:true,replyEnabled:true,replySendStatuses:[503]});let saved,local;try{first.w.document.querySelector('#conversations button[data-conversation-id="one"]').click();await first.until(()=>!!first.w.document.querySelector('.reply-action'),'reply');first.w.document.querySelector('.reply-action').click();const input=first.w.document.querySelector('#message-input');input.value='可能已发送';input.dispatchEvent(new first.w.Event('input',{bubbles:true}));const original=first.w.sessionStorage;Object.defineProperty(first.w,'sessionStorage',{get:()=>({setItem:()=>{throw Error('blocked')},removeItem:()=>{throw Error('blocked')},getItem:original.getItem.bind(original)}),configurable:true});first.w.document.querySelector('#composer').requestSubmit();await first.until(()=>first.w.document.querySelector('#send').textContent==='重试发送','uncertain send');saved=Object.fromEntries(Object.keys(original).map(k=>[k,original.getItem(k)]));local=Object.fromEntries(Object.keys(first.w.localStorage).map(k=>[k,first.w.localStorage.getItem(k)]));first.releaseRead();await new Promise(r=>setTimeout(r,100));}finally{first.dom.window.close();}
 const second=await setup({stallFirstRead:true,initialSession:saved,initialLocal:local});try{second.w.document.querySelector('#conversations button[data-conversation-id="one"]').click();await second.until(()=>second.w.document.querySelector('#messages').textContent.includes('消息 one'),'conversation');assert.equal(second.w.document.querySelector('#message-input').value,'');second.releaseRead();await new Promise(r=>setTimeout(r,100));}finally{second.dom.window.close();}
});


test('an older uncertain send does not suppress a later distinct draft in the same conversation',async()=>{
 const first=await setup({stallFirstRead:true,replyEnabled:true,replySendStatuses:[503]});let saved,local;try{first.w.confirm=()=>true;first.w.document.querySelector('#conversations button[data-conversation-id="one"]').click();await first.until(()=>!!first.w.document.querySelector('.reply-action'),'reply');first.w.document.querySelector('.reply-action').click();const input=first.w.document.querySelector('#message-input');input.value='旧回复';input.dispatchEvent(new first.w.Event('input',{bubbles:true}));first.w.document.querySelector('#composer').requestSubmit();await first.until(()=>first.w.document.querySelector('#send').textContent==='重试发送','uncertain send');first.w.document.querySelector('#discard-send').click();input.value='新的讨论草稿';input.dispatchEvent(new first.w.Event('input',{bubbles:true}));saved=Object.fromEntries(Object.keys(first.w.sessionStorage).map(k=>[k,first.w.sessionStorage.getItem(k)]));local=Object.fromEntries(Object.keys(first.w.localStorage).map(k=>[k,first.w.localStorage.getItem(k)]));first.releaseRead();await new Promise(r=>setTimeout(r,100));}finally{first.dom.window.close();}
 const second=await setup({stallFirstRead:true,initialSession:saved,initialLocal:local});try{second.w.document.querySelector('#conversations button[data-conversation-id="one"]').click();await second.until(()=>second.w.document.querySelector('#message-input').value==='新的讨论草稿','later draft restored');second.releaseRead();await new Promise(r=>setTimeout(r,100));}finally{second.dom.window.close();}
});


test('switching conversations keeps the edited work draft and restores it after authorization',async()=>{
 const f=await setup({stallFirstRead:true,workflowEnabled:true});try{let confirms=0;f.w.confirm=()=>{confirms++;return false;};f.w.document.querySelector('#conversations button[data-conversation-id="one"]').click();await f.until(()=>!!f.w.document.querySelector('#messages input[type=checkbox]'),'message selection');f.w.document.querySelector('#messages input[type=checkbox]').click();f.w.document.querySelector('#draft-button').click();await f.until(()=>!f.w.document.querySelector('#draft').classList.contains('hidden'),'work draft');f.w.document.querySelector('#draft-text').value='整理后的业务上下文';f.w.document.querySelector('#conversations button[data-conversation-id="two"]').click();await f.until(()=>f.w.document.querySelector('#current').textContent.includes('two'),'other conversation');assert.equal(confirms,0);f.w.document.querySelector('#conversations button[data-conversation-id="one"]').click();await f.until(()=>!f.w.document.querySelector('#draft').classList.contains('hidden')&&f.w.document.querySelector('#draft-text').value==='整理后的业务上下文','draft restored');f.releaseRead();await new Promise(r=>setTimeout(r,100));}finally{f.dom.window.close();}
});

test('new discussion messages appear while a work draft and its selection stay intact',async()=>{
 const f=await setup({stallFirstRead:true,workflowEnabled:true});try{
  f.w.document.querySelector('#conversations button[data-conversation-id="one"]').click();await f.until(()=>!!f.w.document.querySelector('#messages input[type=checkbox]'),'selection');f.w.document.querySelector('#messages input[type=checkbox]').click();f.w.document.querySelector('#draft-button').click();await f.until(()=>!f.w.document.querySelector('#open-api-handoff').classList.contains('hidden'),'draft');const input=f.w.document.querySelector('#draft-text');input.value='正在整理业务讨论';input.dispatchEvent(new f.w.Event('input',{bubbles:true}));
  f.setOneRows([{messageId:'new-message',senderSubjectId:'bob',content:'同事的新消息',createdAt:'2026-01-02T00:00:00Z'},{messageId:'message-one',senderSubjectId:'bob',content:'消息 one',createdAt:'2026-01-01T00:00:00Z'}]);f.w.document.querySelector('#refresh').click();await f.until(()=>f.w.document.querySelector('#messages').textContent.includes('同事的新消息'),'new message');assert.equal(input.value,'正在整理业务讨论');assert.equal(f.w.document.querySelector('[data-message-id="message-one"] input').checked,true);assert.equal(f.w.document.querySelector('[data-message-id="new-message"] input').checked,false);await f.w.document.querySelector('#open-api-handoff').click();await f.until(()=>f.grantRequests.length===1,'handoff');assert.deepEqual(f.grantRequests[0].messageIds,['message-one']);f.releaseRead();await new Promise(r=>setTimeout(r,100));
 }finally{f.dom.window.close();}
});

test('drafting catches up in order when more than one page of messages arrives',async()=>{
 const f=await setup({stallFirstRead:true,workflowEnabled:true});try{
  f.w.document.querySelector('#conversations button[data-conversation-id="one"]').click();await f.until(()=>!!f.w.document.querySelector('#messages input[type=checkbox]'),'selection');f.w.document.querySelector('#messages input[type=checkbox]').click();f.w.document.querySelector('#draft-button').click();await f.until(()=>!f.w.document.querySelector('#draft').classList.contains('hidden'),'draft');const incoming=Array.from({length:55},(_,i)=>({messageId:'new-'+String(i).padStart(3,'0'),senderSubjectId:'bob',content:'后续消息 '+i,createdAt:'2026-01-02T00:00:00Z'}));f.setOneRows([...incoming,{messageId:'message-one',senderSubjectId:'bob',content:'消息 one',createdAt:'2026-01-01T00:00:00Z'}]);f.synchronize();await f.until(()=>f.w.document.querySelectorAll('#messages article').length===51,'first page');assert.equal(f.w.document.querySelector('#messages article:last-child').dataset.messageId,'new-049');f.synchronize();await f.until(()=>f.w.document.querySelectorAll('#messages article').length===56,'second page');assert.equal(f.w.document.querySelector('#messages article:last-child').dataset.messageId,'new-054');assert.equal(f.w.document.querySelector('[data-message-id="message-one"] input').checked,true);f.releaseRead();await new Promise(r=>setTimeout(r,100));
 }finally{f.dom.window.close();}
});

test('drafting hides the conversation when incremental message access is revoked',async()=>{
 const f=await setup({stallFirstRead:true,workflowEnabled:true});try{
  f.w.document.querySelector('#conversations button[data-conversation-id="one"]').click();await f.until(()=>!!f.w.document.querySelector('#messages input[type=checkbox]'),'selection');f.w.document.querySelector('#messages input[type=checkbox]').click();f.w.document.querySelector('#draft-button').click();await f.until(()=>!f.w.document.querySelector('#draft').classList.contains('hidden'),'draft');f.setConversationCheckStatus(404);f.synchronize();await f.until(()=>f.w.document.querySelector('#welcome-text').textContent.includes('无法访问'),'access revoked');assert.equal(f.w.document.querySelector('#messages').textContent,'');f.releaseRead();await new Promise(r=>setTimeout(r,100));
 }finally{f.dom.window.close();}
});

test('late incremental messages do not enter another conversation',async()=>{
 const f=await setup({stallFirstRead:true,workflowEnabled:true,holdAfter:true});try{
  f.w.document.querySelector('#conversations button[data-conversation-id="one"]').click();await f.until(()=>!!f.w.document.querySelector('#messages input[type=checkbox]'),'selection');f.w.document.querySelector('#messages input[type=checkbox]').click();f.w.document.querySelector('#draft-button').click();await f.until(()=>!f.w.document.querySelector('#draft').classList.contains('hidden'),'draft');f.setOneRows([{messageId:'new-message',senderSubjectId:'bob',content:'上一会话迟到消息',createdAt:'2026-01-02T00:00:00Z'}]);f.synchronize();await f.until(()=>f.afterHeld(),'incremental request held');f.w.document.querySelector('#conversations button[data-conversation-id="two"]').click();await f.until(()=>f.w.document.querySelector('#current').textContent.includes('two'),'other conversation');f.releaseAfter();await new Promise(r=>setTimeout(r,100));assert.equal(f.w.document.querySelector('#messages').textContent.includes('上一会话迟到消息'),false);f.releaseRead();await new Promise(r=>setTimeout(r,100));
 }finally{f.dom.window.close();}
});

test('an edited work draft survives refresh and is checked before restoring',async()=>{
 const first=await setup({stallFirstRead:true,workflowEnabled:true});let saved;try{
  first.w.document.querySelector('#conversations button[data-conversation-id="one"]').click();await first.until(()=>!!first.w.document.querySelector('#messages input[type=checkbox]'),'selection');first.w.document.querySelector('#messages input[type=checkbox]').click();first.w.document.querySelector('#draft-button').click();await first.until(()=>!first.w.document.querySelector('#draft').classList.contains('hidden'),'draft');
  const input=first.w.document.querySelector('#draft-text');input.value='刷新后继续整理';input.dispatchEvent(new first.w.Event('input',{bubbles:true}));saved=Object.fromEntries(Object.keys(first.w.sessionStorage).map(k=>[k,first.w.sessionStorage.getItem(k)]));first.releaseRead();await new Promise(r=>setTimeout(r,100));
 }finally{first.dom.window.close();}
 const second=await setup({stallFirstRead:true,workflowEnabled:true,initialSession:saved});try{second.w.document.querySelector('#conversations button[data-conversation-id="one"]').click();await second.until(()=>second.w.document.querySelector('#draft-text').value==='刷新后继续整理'&&!second.w.document.querySelector('#draft').classList.contains('hidden'),'draft restored');second.releaseRead();await new Promise(r=>setTimeout(r,100));}finally{second.dom.window.close();}
 const denied=await setup({stallFirstRead:true,workflowEnabled:true,initialSession:saved,contextStatus:404});try{denied.w.document.querySelector('#conversations button[data-conversation-id="one"]').click();await denied.until(()=>denied.w.document.querySelector('#notice').textContent.includes('未恢复工作项草稿'),'source denied');assert.equal(denied.w.document.querySelector('#draft-text').value,'');denied.releaseRead();await new Promise(r=>setTimeout(r,100));}finally{denied.dom.window.close();}
 const ambiguous=await setup({stallFirstRead:true,workflowEnabled:true,initialSession:saved,contextStatus:403});try{const d=ambiguous.w.document;d.querySelector('#conversations button[data-conversation-id="one"]').click();await ambiguous.until(()=>d.querySelector('#notice').textContent.includes('暂时无法核验工作项草稿'),'ambiguous source check');assert.equal(d.querySelector('#draft').classList.contains('hidden'),true);assert.ok(Object.values(ambiguous.w.sessionStorage).some(v=>String(v).includes('刷新后继续整理')));ambiguous.setContextStatus(200);d.querySelector('#conversations button[data-conversation-id="one"]').click();await ambiguous.until(()=>!d.querySelector('#draft').classList.contains('hidden')&&d.querySelector('#draft-text').value==='刷新后继续整理','draft restored after source check');ambiguous.releaseRead();await new Promise(r=>setTimeout(r,100));}finally{ambiguous.dom.window.close();}
});

test('an uncertain handoff survives reload and retries the same request after source authorization',async()=>{
 let saved,request;
 const f=await setup({stallFirstRead:true,workflowEnabled:true,grantStatus:503});try{
  f.w.document.querySelector('#conversations button[data-conversation-id="one"]').click();await f.until(()=>!!f.w.document.querySelector('#messages input[type=checkbox]'),'selection');f.w.document.querySelector('#messages input[type=checkbox]').click();f.w.document.querySelector('#draft-button').click();await f.until(()=>!f.w.document.querySelector('#open-api-handoff').classList.contains('hidden'),'handoff');const input=f.w.document.querySelector('#draft-text');input.value='不应重复交接';input.dispatchEvent(new f.w.Event('input',{bubbles:true}));f.w.document.querySelector('#open-api-handoff').click();await f.until(()=>f.w.document.querySelector('#handoff-status').textContent.includes('交接结果未确认'),'uncertain');request=f.grantRequests[0];saved=Object.fromEntries(Object.keys(f.w.sessionStorage).map(k=>[k,f.w.sessionStorage.getItem(k)]));f.releaseRead();await new Promise(r=>setTimeout(r,100));
 }finally{f.dom.window.close();}
 const restored=await setup({stallFirstRead:true,workflowEnabled:true,initialSession:saved});try{restored.w.document.querySelector('#conversations button[data-conversation-id="one"]').click();await restored.until(()=>restored.w.document.querySelector('#open-api-handoff').textContent==='重试交接','same request ready');assert.equal(restored.w.document.querySelector('#draft-text').value,'不应重复交接');assert.equal(restored.w.document.querySelector('#draft-text').disabled,true);assert.equal(restored.w.document.querySelector('#open-api-create').classList.contains('hidden'),true);restored.w.document.querySelector('#open-api-handoff').click();await restored.until(()=>!restored.w.document.querySelector('#open-api-handoff-link').classList.contains('hidden'),'handoff confirmed');assert.deepEqual(restored.grantRequests[0],request);assert.equal(Object.values(restored.w.sessionStorage).some(v=>String(v).includes('不应重复交接')),false);restored.releaseRead();await new Promise(r=>setTimeout(r,100));}finally{restored.dom.window.close();}
 const denied=await setup({stallFirstRead:true,workflowEnabled:true,initialSession:saved,contextStatus:404});try{denied.w.document.querySelector('#conversations button[data-conversation-id="one"]').click();await denied.until(()=>denied.w.document.querySelector('#notice').textContent.includes('未恢复工作项草稿'),'source denied');assert.equal(denied.w.document.querySelector('#draft-text').value,'');assert.equal(denied.grantRequests.length,0);denied.releaseRead();await new Promise(r=>setTimeout(r,100));}finally{denied.dom.window.close();}
 const ambiguous=await setup({stallFirstRead:true,workflowEnabled:true,initialSession:saved,contextStatus:403});try{const d=ambiguous.w.document;d.querySelector('#conversations button[data-conversation-id="one"]').click();await ambiguous.until(()=>d.querySelector('#notice').textContent.includes('暂时无法核验工作项草稿'),'ambiguous grant source check');assert.equal(ambiguous.grantRequests.length,0);assert.ok(Object.values(ambiguous.w.sessionStorage).some(v=>String(v).includes('不应重复交接')));ambiguous.setContextStatus(200);d.querySelector('#conversations button[data-conversation-id="one"]').click();await ambiguous.until(()=>d.querySelector('#open-api-handoff').textContent==='重试交接','original grant restored');d.querySelector('#open-api-handoff').click();await ambiguous.until(()=>ambiguous.grantRequests.length===1,'original grant retried');assert.deepEqual(ambiguous.grantRequests[0],request);ambiguous.releaseRead();await new Promise(r=>setTimeout(r,100));}finally{ambiguous.dom.window.close();}
 const other=await setup({stallFirstRead:true,workflowEnabled:true,userSubject:'bob',initialSession:saved});try{other.w.document.querySelector('#conversations button[data-conversation-id="one"]').click();await other.until(()=>other.w.document.querySelector('#messages').textContent.includes('消息 one'),'other account');await new Promise(r=>setTimeout(r,100));assert.equal(other.w.document.querySelector('#draft-text').value,'');assert.equal(other.grantRequests.length,0);other.releaseRead();await new Promise(r=>setTimeout(r,100));}finally{other.dom.window.close();}
 const delayed=await setup({stallFirstRead:true,workflowEnabled:true,initialSession:saved,grantCapabilityStatus:503});try{delayed.w.document.querySelector('#conversations button[data-conversation-id="one"]').click();await delayed.until(()=>!delayed.w.document.querySelector('#retry-open-api-capability').classList.contains('hidden'),'capability unavailable');assert.equal(delayed.w.document.querySelector('#draft-text').disabled,true);delayed.setGrantCapabilityStatus(200);delayed.w.document.querySelector('#retry-open-api-capability').click();await delayed.until(()=>delayed.w.document.querySelector('#open-api-handoff').textContent==='重试交接'&&!delayed.w.document.querySelector('#open-api-handoff').classList.contains('hidden'),'capability restored');delayed.w.document.querySelector('#open-api-handoff').click();await delayed.until(()=>delayed.grantRequests.length===1,'original retry');assert.deepEqual(delayed.grantRequests[0],request);delayed.releaseRead();await new Promise(r=>setTimeout(r,100));}finally{delayed.dom.window.close();}
 const expired=await setup({stallFirstRead:true,workflowEnabled:true,initialSession:saved,grantStatus:409});try{expired.w.confirm=()=>true;expired.w.document.querySelector('#conversations button[data-conversation-id="one"]').click();await expired.until(()=>expired.w.document.querySelector('#open-api-handoff').textContent==='重试交接','expired request restored');expired.w.document.querySelector('#open-api-handoff').click();await expired.until(()=>expired.w.document.querySelector('#handoff-status').textContent.includes('已过期'),'expired explained');assert.equal(expired.w.document.querySelector('#open-api-handoff-link').classList.contains('hidden'),true);expired.w.document.querySelector('#close-draft').click();assert.equal(Object.values(expired.w.sessionStorage).some(v=>String(v).includes('不应重复交接')),false);expired.releaseRead();await new Promise(r=>setTimeout(r,100));}finally{expired.dom.window.close();}
});

test('confirmed handoff is not exposed until the recoverable request is removed',async()=>{
 const f=await setup({stallFirstRead:true,workflowEnabled:true});try{
  f.w.document.querySelector('#conversations button[data-conversation-id="one"]').click();await f.until(()=>!!f.w.document.querySelector('#messages input[type=checkbox]'),'selection');f.w.document.querySelector('#messages input[type=checkbox]').click();f.w.document.querySelector('#draft-button').click();await f.until(()=>!f.w.document.querySelector('#open-api-handoff').classList.contains('hidden'),'handoff');const storage=f.w.sessionStorage,fetch=f.w.fetch;let release;f.w.fetch=async(...args)=>{const response=await fetch(...args);if(String(args[0]).endsWith('/discussion-grants'))await new Promise(r=>{release=r});return response};f.w.document.querySelector('#open-api-handoff').click();await f.until(()=>!!release,'request held');Object.defineProperty(f.w,'sessionStorage',{get:()=>({getItem:storage.getItem.bind(storage),setItem:()=>{throw Error('blocked')},removeItem:()=>{throw Error('blocked')}}),configurable:true});release();await f.until(()=>f.w.document.querySelector('#handoff-status').textContent.includes('无法清除'),'storage failure');assert.equal(f.w.document.querySelector('#open-api-handoff-link').classList.contains('hidden'),true);assert.equal(f.w.document.querySelector('#open-api-create').classList.contains('hidden'),true);Object.defineProperty(f.w,'sessionStorage',{get:()=>storage,configurable:true});f.w.fetch=fetch;f.w.document.querySelector('#open-api-handoff').click();await f.until(()=>!f.w.document.querySelector('#open-api-handoff-link').classList.contains('hidden'),'retry after storage restored');assert.deepEqual(f.grantRequests[1],f.grantRequests[0]);f.releaseRead();await new Promise(r=>setTimeout(r,100));
 }finally{f.dom.window.close();}
});

test('handoff is stopped if an already saved work draft cannot be removed',async()=>{
 const f=await setup({stallFirstRead:true,workflowEnabled:true});try{
  f.w.document.querySelector('#conversations button[data-conversation-id="one"]').click();await f.until(()=>!!f.w.document.querySelector('#messages input[type=checkbox]'),'selection');f.w.document.querySelector('#messages input[type=checkbox]').click();f.w.document.querySelector('#draft-button').click();await f.until(()=>!f.w.document.querySelector('#open-api-handoff').classList.contains('hidden'),'handoff');const input=f.w.document.querySelector('#draft-text');input.value='已保存的整理';input.dispatchEvent(new f.w.Event('input',{bubbles:true}));const storage=f.w.sessionStorage;Object.defineProperty(f.w,'sessionStorage',{get:()=>({getItem:storage.getItem.bind(storage),setItem:()=>{throw Error('blocked')},removeItem:()=>{throw Error('blocked')}}),configurable:true});f.w.document.querySelector('#open-api-handoff').click();assert.equal(f.grantRequests.length,0);assert.match(f.w.document.querySelector('#handoff-status').textContent,/无法清除/);f.releaseRead();await new Promise(r=>setTimeout(r,100));
 }finally{f.dom.window.close();}
});

test('work drafts belong to the current account and are cleared on logout',async()=>{
 const first=await setup({stallFirstRead:true,workflowEnabled:true});let saved;try{
  first.w.document.cookie='XSRF-TOKEN=test';first.w.confirm=()=>true;first.w.document.querySelector('#conversations button[data-conversation-id="one"]').click();await first.until(()=>!!first.w.document.querySelector('#messages input[type=checkbox]'),'selection');first.w.document.querySelector('#messages input[type=checkbox]').click();first.w.document.querySelector('#draft-button').click();await first.until(()=>!first.w.document.querySelector('#draft').classList.contains('hidden'),'draft');const input=first.w.document.querySelector('#draft-text');input.value='本人工作项草稿';input.dispatchEvent(new first.w.Event('input',{bubbles:true}));saved=Object.fromEntries(Object.keys(first.w.sessionStorage).map(k=>[k,first.w.sessionStorage.getItem(k)]));first.w.document.querySelector('#logout').click();await first.until(()=>first.w.document.querySelector('#account').textContent==='未连接','logout');assert.equal(Object.values(first.w.sessionStorage).some(v=>String(v).includes('本人工作项草稿')),false);first.releaseRead();await new Promise(r=>setTimeout(r,100));
 }finally{first.dom.window.close();}
 const other=await setup({stallFirstRead:true,workflowEnabled:true,userSubject:'bob',initialSession:saved});try{other.w.document.querySelector('#conversations button[data-conversation-id="one"]').click();await other.until(()=>other.w.document.querySelector('#messages').textContent.includes('消息 one'),'conversation');await new Promise(r=>setTimeout(r,100));assert.equal(other.w.document.querySelector('#draft-text').value,'');other.releaseRead();await new Promise(r=>setTimeout(r,100));}finally{other.dom.window.close();}
});


test('a saved work draft is not revealed when its source messages become inaccessible',async()=>{
 const f=await setup({stallFirstRead:true,workflowEnabled:true});try{f.w.document.querySelector('#conversations button[data-conversation-id="one"]').click();await f.until(()=>!!f.w.document.querySelector('#messages input[type=checkbox]'),'message selection');f.w.document.querySelector('#messages input[type=checkbox]').click();f.w.document.querySelector('#draft-button').click();await f.until(()=>!f.w.document.querySelector('#draft').classList.contains('hidden'),'draft');f.w.document.querySelector('#draft-text').value='不应恢复的业务内容';f.w.document.querySelector('#conversations button[data-conversation-id="two"]').click();await f.until(()=>f.w.document.querySelector('#current').textContent.includes('two'),'other');f.setContextStatus(404);f.w.document.querySelector('#conversations button[data-conversation-id="one"]').click();await f.until(()=>f.w.document.querySelector('#notice').textContent.includes('未恢复工作项草稿'),'permission denied');assert.equal(f.w.document.querySelector('#draft').classList.contains('hidden'),true);assert.equal(f.w.document.querySelector('#draft-text').value,'');f.releaseRead();await new Promise(r=>setTimeout(r,100));}finally{f.dom.window.close();}
});

test('an uncertain handoff is not silently stored as a new editable draft',async()=>{
 const f=await setup({stallFirstRead:true,workflowEnabled:true,grantStatus:503});try{let asked=0;f.w.confirm=()=>{asked++;return false;};f.w.document.querySelector('#conversations button[data-conversation-id="one"]').click();await f.until(()=>!!f.w.document.querySelector('#messages input[type=checkbox]'),'message selection');f.w.document.querySelector('#messages input[type=checkbox]').click();f.w.document.querySelector('#draft-button').click();await f.until(()=>!f.w.document.querySelector('#open-api-handoff').classList.contains('hidden'),'handoff');f.w.document.querySelector('#open-api-handoff').click();await f.until(()=>f.w.document.querySelector('#handoff-status').textContent.includes('交接结果未确认'),'uncertain');f.w.document.querySelector('#conversations button[data-conversation-id="two"]').click();await new Promise(r=>setTimeout(r,100));assert.equal(asked,1);assert.equal(f.w.document.querySelector('#current').textContent.includes('one'),true);assert.equal(f.w.document.querySelector('#draft').classList.contains('hidden'),false);f.releaseRead();await new Promise(r=>setTimeout(r,100));}finally{f.dom.window.close();}
});


test('a recovered work draft keeps its original message ids even after newer messages move them out of view',async()=>{
 const f=await setup({stallFirstRead:true,workflowEnabled:true});try{f.w.document.querySelector('#conversations button[data-conversation-id="one"]').click();await f.until(()=>!!f.w.document.querySelector('#messages input[type=checkbox]'),'selection');f.w.document.querySelector('#messages input[type=checkbox]').click();f.w.document.querySelector('#draft-button').click();await f.until(()=>!f.w.document.querySelector('#draft').classList.contains('hidden'),'draft');f.w.document.querySelector('#draft-text').value='保留原始讨论';f.w.document.querySelector('#conversations button[data-conversation-id="two"]').click();await f.until(()=>f.w.document.querySelector('#current').textContent.includes('two'),'other');f.setOneRows([{messageId:'new',senderSubjectId:'bob',content:'新消息',createdAt:'2026-02-01T00:00:00Z'}]);f.w.document.querySelector('#conversations button[data-conversation-id="one"]').click();await f.until(()=>!f.w.document.querySelector('#draft').classList.contains('hidden')&&f.w.document.querySelector('#draft-text').value==='保留原始讨论','draft restored');assert.match(f.w.document.querySelector('#handoff-hint').textContent,/部分原消息/);await f.until(()=>!f.w.document.querySelector('#open-api-handoff').classList.contains('hidden'),'handoff ready');f.w.document.querySelector('#open-api-handoff').click();await f.until(()=>f.grantRequests.length===1,'grant request');assert.deepEqual(f.grantRequests[0].messageIds,['message-one']);assert.equal(f.grantRequests[0].text,'保留原始讨论');f.releaseRead();await new Promise(r=>setTimeout(r,100));}finally{f.dom.window.close();}
});

test('returning to a linked discussion keeps an unfinished work draft',async()=>{
 const f=await setup({stallFirstRead:true,workflowEnabled:true});try{let confirms=0;f.w.confirm=()=>{confirms++;return false};f.w.document.querySelector('#conversations button[data-conversation-id="one"]').click();await f.until(()=>!!f.w.document.querySelector('#messages input[type=checkbox]'),'selection');f.w.document.querySelector('#messages input[type=checkbox]').click();f.w.document.querySelector('#draft-button').click();await f.until(()=>!f.w.document.querySelector('#draft').classList.contains('hidden'),'draft');f.w.document.querySelector('#draft-text').value='返回讨论前的整理';f.w.location.hash='#/conversation-source?conversation=one&message=message-one';await f.until(()=>!f.w.document.querySelector('#linked-source').classList.contains('hidden'),'source opened');await f.until(()=>!f.w.document.querySelector('#draft').classList.contains('hidden')&&f.w.document.querySelector('#draft-text').value==='返回讨论前的整理','draft restored');assert.equal(confirms,0);f.releaseRead();await new Promise(r=>setTimeout(r,100));}finally{f.dom.window.close();}
});


test('a temporarily unavailable saved work draft can be retried from the same conversation',async()=>{
 const f=await setup({stallFirstRead:true,workflowEnabled:true});try{f.w.document.querySelector('#conversations button[data-conversation-id="one"]').click();await f.until(()=>!!f.w.document.querySelector('#messages input[type=checkbox]'),'selection');f.w.document.querySelector('#messages input[type=checkbox]').click();f.w.document.querySelector('#draft-button').click();await f.until(()=>!f.w.document.querySelector('#draft').classList.contains('hidden'),'draft');f.w.document.querySelector('#draft-text').value='稍后继续';f.w.document.querySelector('#conversations button[data-conversation-id="two"]').click();await f.until(()=>f.w.document.querySelector('#current').textContent.includes('two'),'other');f.setContextStatus(503);f.w.document.querySelector('#conversations button[data-conversation-id="one"]').click();await f.until(()=>f.w.document.querySelector('#notice').textContent.includes('暂时无法核验工作项草稿'),'temporary failure');f.setContextStatus(200);f.w.document.querySelector('#conversations button[data-conversation-id="one"]').click();await f.until(()=>!f.w.document.querySelector('#draft').classList.contains('hidden')&&f.w.document.querySelector('#draft-text').value==='稍后继续','retry restored');f.releaseRead();await new Promise(r=>setTimeout(r,100));}finally{f.dom.window.close();}
});
