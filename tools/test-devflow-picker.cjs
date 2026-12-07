// Requires jsdom 27 available to Node (for example via NODE_PATH); no live services are contacted.
const {test}=require('node:test');
const assert=require('node:assert/strict');
const fs=require('node:fs');
const path=require('node:path');
const {JSDOM}=require('jsdom');

test('picker keeps earlier page selectable and clears credentials on close',async()=>{
  const base=path.join(__dirname,'../msgflow-app/src/main/resources/static');
  const html=fs.readFileSync(path.join(base,'index.html'),'utf8');
  const dom=new JSDOM(html,{url:'https://msgflow.test/',runScripts:'outside-only'}),w=dom.window;
  w.document.cookie='XSRF-TOKEN=test-csrf';
  w.HTMLDialogElement.prototype.showModal=function(){this.open=true};w.HTMLDialogElement.prototype.close=function(){this.open=false};
  w.setInterval=()=>0;w.BroadcastChannel=class{postMessage(){}close(){}};
  const id='48ce90ea-6206-46a6-b00a-a2c7356a9046',id2='848ce90e-6206-46a6-b00a-a2c7356a9046';
  const search=[],confirmations=[],publications=[],requirementLinks=[];let scopes=['work-items:read','test-cases:read'];
  w.fetch=async(url,options={})=>{
    const u=String(url);let status=200,data={};
    if(u==='/api/identity/me')data={subjectId:'alice',tenantId:'chat-team'};
    else if(u==='/api/workflow/capability')data={available:true};
    else if(u==='/api/conversations/recent?limit=50')data=[{conversationId:'room',activityAt:'2026-12-02T00:00:00Z'},{conversationId:'room2',activityAt:'2026-12-01T00:00:00Z'}];
    else if(u==='/api/devflow/open/capability')data={available:true,origin:'https://devflow.test'};
    else if(u==='/api/devflow/open/requirements/discussion-source/capability')data={available:true};
    else if(u==='/api/devflow/open/requirements/discussion-source/link'){requirementLinks.push({body:JSON.parse(options.body),key:options.headers['X-DevFlow-Api-Key']});status=requirementLinks.length===1?502:204;}
    else if(u==='/api/devflow/open/me'){assert.equal(options.headers['X-CSRF-TOKEN'],'test-csrf');data={accountId:id,username:'alice',scopes};}
    else if(u==='/api/devflow/open/tenants')data=JSON.parse(options.body).after?{items:[{id:'next-team',name:'其他中心'}],nextCursor:null,incomplete:false}:{items:[{id:'dev-team',name:'研发中心'}],nextCursor:'dev-team',incomplete:false};
    else if(u==='/api/devflow/open/projects')data=JSON.parse(options.body).after?{items:[{id:'p2',name:'其他项目'}],nextCursor:null,incomplete:false}:{items:[{id:'p',name:'交付项目'}],nextCursor:'p',incomplete:false};
    else if(u==='/api/devflow/open/invited-projects')data={items:[{tenant:'owner-team',id:'shared',name:'受邀项目'}],nextCursor:null};
    else if(u==='/api/conversations/room/messages?limit=50')data=[{messageId:'m1',senderSubjectId:'alice',content:'需求讨论',createdAt:'2026-12-02T00:00:00Z'}];
    else if(u==='/api/conversations/room/work-item-drafts')data={editableText:'需求讨论摘要',truncated:true};
    else if(u==='/api/discussion-grants/capability')data={productOrigin:'https://devflow.test'};
    else if(u==='/api/conversations/room/discussion-grants')data={};
    else if(u==='/api/devflow/open/discussions/confirm'){
      confirmations.push({body:JSON.parse(options.body),key:options.headers['X-DevFlow-Api-Key']});
      data={workItemId:confirmations.at(-1).body.confirmation.workItemId,state:confirmations.length===1?'CREATED_PENDING':'LINKED'};
    }
    else if(u==='/api/devflow/open/discussions/publish'){publications.push({body:JSON.parse(options.body),key:options.headers['X-DevFlow-Api-Key']});if(publications.length===1)status=502;}
    else if(u==='/api/im/capability')data={available:false};
    else if(u==='/api/devflow/open/work-items/search'){
      const body=JSON.parse(options.body);search.push(body);
      assert.equal(options.headers['X-DevFlow-Api-Key'],'dfk_'+'a'.repeat(43));
      data=body.before?{items:[{id:id2,code:'TASK-00002',title:'second'}],nextCursor:null}:{items:[{id,code:'TASK-00001',title:'first'}],nextCursor:id2};
    }else if(u==='/api/devflow/open/requirements/search'){
      data={items:[{id,code:'REQ-00001',title:'数据空间需求',version:1}],nextCursor:null};
    }else if(u==='/api/devflow/open/test-cases/search'){
      const body=JSON.parse(options.body);search.push(body);
      assert.equal(options.headers['X-DevFlow-Api-Key'],'dfk_'+'a'.repeat(43));
      data={items:[{id,code:'CASE-00001',title:'test case',version:1}],nextCursor:null};
    }else if(u!=='/api/csrf')status=404;
    return {status,ok:status>=200&&status<300,redirected:false,headers:{get:()=> 'application/json'},json:async()=>data};
  };
  for(const match of html.matchAll(/<script src="([^"]+)" defer><\/script>/g))w.eval(fs.readFileSync(path.join(base,match[1].replace(/^\//,'')),'utf8'));
  const until=async predicate=>{for(let n=0;n<100;n++){if(predicate())return;await new Promise(resolve=>setTimeout(resolve,10));}throw new Error('UI did not reach expected state: '+w.document.getElementById('devflow-directory-status').textContent)};
  try{
    await until(()=>w.document.querySelector('#conversations button')&&!w.document.getElementById('open-devflow-picker').classList.contains('hidden'));
    w.document.querySelector('#conversations button').click();await until(()=>!w.document.getElementById('chat').classList.contains('hidden'));
    w.document.getElementById('open-devflow-picker').click();
    w.document.getElementById('devflow-key').value='dfk_'+'a'.repeat(43);
    w.document.getElementById('devflow-load-tenants').click();
    await until(()=>Array.from(w.document.getElementById('devflow-tenant').options).some(x=>x.value==='dev-team'));
    assert.match(w.document.getElementById('devflow-identity').textContent,/alice/);
    assert.equal(w.document.querySelector('#devflow-kind option[value="requirements"]').disabled,true);
    assert.equal(w.document.querySelector('#devflow-kind option[value="work-items"]').disabled,false);
    assert.equal(w.document.querySelector('#devflow-kind option[value="test-cases"]').disabled,false);
    scopes=['requirements:read'];w.document.getElementById('devflow-key').dispatchEvent(new w.Event('input'));
    w.document.getElementById('devflow-load-tenants').click();await until(()=>w.document.getElementById('devflow-kind').value==='all');
    assert.equal(w.document.querySelector('#devflow-kind option[value="work-items"]').disabled,true);
    scopes=['work-items:read','test-cases:read'];w.document.getElementById('devflow-key').dispatchEvent(new w.Event('input'));
    w.document.getElementById('devflow-load-tenants').click();await until(()=>!w.document.querySelector('#devflow-kind option[value="work-items"]').disabled);
    w.document.getElementById('devflow-more-tenants').click();await until(()=>Array.from(w.document.getElementById('devflow-tenant').options).some(x=>x.value==='next-team'));
    w.document.getElementById('devflow-tenant').value='dev-team';w.document.getElementById('devflow-tenant').dispatchEvent(new w.Event('change'));
    await until(()=>Array.from(w.document.getElementById('devflow-project').options).some(x=>x.value==='p'));
    w.document.getElementById('devflow-more-projects').click();await until(()=>Array.from(w.document.getElementById('devflow-project').options).some(x=>x.value==='p2'));
    w.document.getElementById('devflow-project').value='p';w.document.getElementById('devflow-query').value='1';
    w.document.getElementById('devflow-kind').value='all';
    w.document.getElementById('devflow-search-form').dispatchEvent(new w.Event('submit',{bubbles:true,cancelable:true}));
    await until(()=>w.document.querySelectorAll('.devflow-result').length===2);
    assert.match(w.document.getElementById('devflow-results').textContent,/TASK-00001/);
    assert.match(w.document.getElementById('devflow-results').textContent,/CASE-00001/);
    w.document.getElementById('devflow-more').click();await until(()=>w.document.querySelectorAll('.devflow-result').length===3);
    assert.match(w.document.getElementById('devflow-results').textContent,/TASK-00002/);
    w.document.getElementById('devflow-kind').value='work-items';w.document.getElementById('devflow-query').value='TASK';
    w.document.getElementById('devflow-search-form').dispatchEvent(new w.Event('submit',{bubbles:true,cancelable:true}));
    await until(()=>w.document.querySelectorAll('.devflow-result').length===1);
    w.document.getElementById('devflow-more').click();await until(()=>w.document.querySelectorAll('.devflow-result').length===2);
    w.document.getElementById('devflow-query').value='changed';w.document.querySelector('.devflow-result').click();
    assert.equal(w.document.getElementById('message-input').value,'');
    w.document.getElementById('devflow-load-invited').click();
    await until(()=>Array.from(w.document.getElementById('devflow-project').options).some(x=>x.value==='owner-team/shared'));
    w.document.getElementById('devflow-project').value='owner-team/shared';w.document.getElementById('devflow-project').dispatchEvent(new w.Event('change'));
    w.document.getElementById('devflow-kind').value='test-cases';w.document.getElementById('devflow-query').value='CASE-1';w.document.getElementById('devflow-search-form').dispatchEvent(new w.Event('submit',{bubbles:true,cancelable:true}));
    await until(()=>w.document.querySelectorAll('.devflow-result').length===1);
    assert.equal(search.at(-1).tenant,'owner-team');assert.equal(search.at(-1).project,'shared');
    w.document.querySelector('.devflow-result').click();
    assert.match(w.document.getElementById('message-input').value,new RegExp(id));
    assert.match(w.document.getElementById('message-input').value,/owner-team/);
    assert.match(w.document.getElementById('message-input').value,/#\/test-case\?/);
    assert.equal(w.document.getElementById('devflow-key').value,'');assert.equal(search.length,6);
    assert.equal(w.document.getElementById('devflow-identity').textContent,'');
    assert.equal(w.document.getElementById('devflow-tenant').options.length,1);
    assert.equal(w.document.getElementById('devflow-project').options.length,1);
    w.document.querySelector('#messages input[type=checkbox]').click();
    scopes=['requirements:read','requirements:write'];w.document.getElementById('open-devflow-picker').click();
    w.document.getElementById('devflow-key').value='dfk_'+'a'.repeat(43);w.document.getElementById('devflow-load-tenants').click();
    await until(()=>Array.from(w.document.getElementById('devflow-tenant').options).some(x=>x.value==='dev-team'));
    w.document.getElementById('devflow-tenant').value='dev-team';w.document.getElementById('devflow-tenant').dispatchEvent(new w.Event('change'));
    await until(()=>Array.from(w.document.getElementById('devflow-project').options).some(x=>x.value==='p'));
    w.document.getElementById('devflow-project').value='p';w.document.getElementById('devflow-kind').value='requirements';w.document.getElementById('devflow-query').value='REQ-1';
    w.document.getElementById('devflow-search-form').dispatchEvent(new w.Event('submit',{bubbles:true,cancelable:true}));await until(()=>w.document.querySelector('.devflow-associate'));
    w.document.querySelector('.devflow-associate').click();await until(()=>w.document.getElementById('devflow-search-status').textContent.includes('未确认'));
    w.document.querySelector('.devflow-associate').click();await until(()=>w.document.getElementById('devflow-search-status').textContent.includes('已关联'));
    assert.deepEqual(requirementLinks[0],requirementLinks[1]);assert.deepEqual(requirementLinks[0].body.messageIds,['m1']);assert.equal(requirementLinks[0].body.requirementId,id);
    w.document.getElementById('close-devflow-picker').click();assert.equal(w.document.getElementById('devflow-key').value,'');
    w.document.getElementById('draft-button').click();
    await until(()=>!w.document.getElementById('open-api-handoff').classList.contains('hidden'));
    assert.equal(w.document.getElementById('draft-truncated').classList.contains('hidden'),false);
    assert.match(w.document.getElementById('draft-truncated').textContent,/原讨论/);
    w.document.getElementById('open-api-handoff').click();await until(()=>!w.document.getElementById('open-api-create').classList.contains('hidden'));
    w.document.getElementById('open-api-create').click();scopes=['work-items:read','work-items:write'];
    w.document.getElementById('devflow-key').value='dfk_'+'a'.repeat(43);w.document.getElementById('devflow-load-tenants').click();
    await until(()=>Array.from(w.document.getElementById('devflow-tenant').options).some(x=>x.value==='dev-team'));
    w.document.getElementById('devflow-tenant').value='dev-team';w.document.getElementById('devflow-tenant').dispatchEvent(new w.Event('change'));
    await until(()=>Array.from(w.document.getElementById('devflow-project').options).some(x=>x.value==='p'));
    w.document.getElementById('devflow-project').value='p';w.document.getElementById('devflow-create-title').value='处理需求';w.document.getElementById('devflow-create-submit').click();
    await until(()=>w.document.getElementById('devflow-create-status').textContent.includes('关联尚未确认'));
    assert.equal(w.document.getElementById('direct-recovery').classList.contains('hidden'),false);
    assert.equal(w.document.getElementById('direct-recovery-link').href,w.document.getElementById('devflow-create-link').href);
    const recovery=w.sessionStorage.getItem('msgflow:direct-create-recovery');assert.ok(recovery&&!recovery.includes('dfk_')&&!recovery.includes('需求讨论摘要')&&!recovery.includes('grant1-'));
    assert.deepEqual(JSON.parse(recovery)[0].source,{conversation:'room',messageIds:['m1']});
    assert.equal(w.document.getElementById('devflow-create-link').classList.contains('hidden'),false);
    assert.equal(w.document.getElementById('devflow-create-link').textContent,'在 DevFlow 核对');
    assert.match(w.document.getElementById('devflow-create-link').href,/#\/work-item\?/);
    assert.equal(w.document.getElementById('open-api-handoff-link').classList.contains('hidden'),true);
    assert.equal(w.document.getElementById('devflow-key').disabled,true);w.document.getElementById('devflow-create-submit').click();
    await until(()=>w.document.getElementById('devflow-create-status').textContent.includes('发送结果未确认'));
    assert.equal(w.document.getElementById('direct-recovery').classList.contains('hidden'),false);
    let prompts=0;w.confirm=()=>{prompts++;return false};w.document.querySelector('#conversations button[data-conversation-id="room2"]').click();
    assert.equal(prompts,1);assert.equal(w.document.getElementById('devflow-picker').open,true);assert.match(w.document.getElementById('current').textContent,/room/);
    assert.equal(w.document.getElementById('devflow-create-link').textContent,'在 DevFlow 查看');
    assert.deepEqual(confirmations[0],confirmations[1]);assert.equal(confirmations[0].body.confirmation.description,'需求讨论摘要');
    assert.match(w.document.getElementById('devflow-create-link').href,/#\/work-item\?/);
    assert.equal(w.document.getElementById('devflow-create-submit').classList.contains('hidden'),true);
    assert.equal(w.document.getElementById('open-api-handoff-link').classList.contains('hidden'),true);
    w.document.getElementById('devflow-direct-publish-retry').click();await until(()=>w.document.getElementById('devflow-create-status').textContent.includes('已关联并发送到会话'));
    assert.deepEqual(publications[0],publications[1]);assert.equal(confirmations.length,2);
    assert.equal(w.document.getElementById('direct-recovery').classList.contains('hidden'),true);
    w.document.getElementById('message-input').value='尚未发送的说明';w.document.getElementById('close-devflow-picker').click();
    assert.equal(w.document.getElementById('devflow-picker').open,false);
    assert.equal(w.document.getElementById('devflow-key').value,'');
    assert.equal(w.document.getElementById('draft').classList.contains('hidden'),true);
    assert.equal(w.document.getElementById('draft-truncated').classList.contains('hidden'),true);
    assert.equal(w.document.getElementById('message-input').value,'尚未发送的说明');
    await until(()=>!w.document.querySelector('#messages input:checked'));
  }finally{dom.window.close();}
});

test('multiple pending work items can be selected and removed independently',async()=>{
  const base=path.join(__dirname,'../msgflow-app/src/main/resources/static');
  const html=fs.readFileSync(path.join(base,'index.html'),'utf8');
  const dom=new JSDOM(html,{url:'https://msgflow.test/',runScripts:'outside-only'}),w=dom.window;
  w.setInterval=()=>0;w.BroadcastChannel=class{postMessage(){}close(){}};
  const first={owner:'alice',ownerTenant:'chat-team',origin:'https://devflow.test',tenant:'dev-team',project:'project-one',workItemId:'48ce90ea-6206-46a6-b00a-a2c7356a9046'};
  const second={...first,project:'project-two',workItemId:'848ce90e-6206-46a6-b00a-a2c7356a9046'};
  w.sessionStorage.setItem('msgflow:direct-create-recovery',JSON.stringify([first,second]));
  w.fetch=async url=>{const u=String(url);let data={},status=200;
    if(u==='/api/identity/me')data={subjectId:'alice',tenantId:'chat-team'};
    else if(u==='/api/devflow/open/capability')data={available:true,origin:'https://devflow.test'};
    else if(u==='/api/conversations/recent?limit=50')data=[];
    else if(u!=='/api/csrf')status=404;
    return {status,ok:status===200,redirected:false,headers:{get:()=> 'application/json'},json:async()=>data};};
  for(const match of html.matchAll(/<script src="([^"]+)" defer><\/script>/g))w.eval(fs.readFileSync(path.join(base,match[1].replace(/^\//,'')),'utf8'));
  try{
    for(let n=0;n<100&&w.document.getElementById('direct-recovery').classList.contains('hidden');n++)await new Promise(resolve=>setTimeout(resolve,10));
    const select=w.document.getElementById('direct-recovery-select');
    assert.ok(select);assert.equal(select.options.length,2);
    assert.match(select.options[1].textContent,/project-two/);
    select.selectedIndex=1;select.dispatchEvent(new w.Event('change'));
    assert.match(w.document.getElementById('direct-recovery-link').href,/848ce90e-6206-46a6-b00a-a2c7356a9046/);
    w.document.getElementById('forget-direct-recovery').click();
    assert.deepEqual(JSON.parse(w.sessionStorage.getItem('msgflow:direct-create-recovery')).map(x=>x.workItemId),[first.workItemId]);
    assert.match(w.document.getElementById('direct-recovery-link').href,/48ce90ea-6206-46a6-b00a-a2c7356a9046/);
  }finally{dom.window.close();}
});
