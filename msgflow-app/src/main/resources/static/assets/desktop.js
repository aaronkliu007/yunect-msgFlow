(() => {
  'use strict';
  const $ = id => document.getElementById(id);
  const state = { user: null, conversation: null, directPeer:null, senderNames:new Map(), items: [], selected: new Set(), after: null, generation: 0, draftGeneration: 0, draftOriginal: '', hasOlder: false, hasNewer: false, targetMessage: null, browsingHistory: false, sourceLink: null, cardVerifiers: [], directoryAvailable:false, accessSuspended:false, accessCheck:false, suspendedDraft:false };
  let workflowAvailable=false,workflowCapabilityKnown=false,workflowCapabilityPending=false,workflowCapabilityGeneration=0;
  const labelVersions=new WeakMap();let currentLabelVersion=0;
  const show = (el, yes) => el.classList.toggle('hidden', !yes);
  function notice(text) { $('notice').textContent = text; show($('notice'), !!text); }
  async function loadWorkflowCapability(){const user=state.user;if(!user||workflowCapabilityPending)return;const sequence=++workflowCapabilityGeneration;workflowCapabilityPending=true;try{const result=await api('/api/workflow/capability');if(user!==state.user||sequence!==workflowCapabilityGeneration)return;if(typeof result?.available!=='boolean')throw new Error('invalid capability');workflowCapabilityKnown=true;if(!result.available||workflowAvailable)return;workflowAvailable=true;if(state.sourceLink?.recovery&&$('draft').classList.contains('hidden'))show($('source-recreate-draft'),true);if(state.conversation&&!state.accessSuspended){const box=$('messages'),top=box.scrollTop,anchor=captureMessagePosition(box,new Set(state.items.map(item=>item.messageId)));drawMessages();restoreMessagePosition(box,anchor,top);show($('draft-button'),true);void restoreWorkDraft(state.conversation,state.generation);}}catch(error){if(user===state.user&&sequence===workflowCapabilityGeneration&&error.login)failure(error);}finally{if(sequence===workflowCapabilityGeneration)workflowCapabilityPending=false;}}
  const messageSearch={generation:0,keyword:'',cursor:null,busy:false,validating:false,seen:new Set()};
  function closeMessageSearch(){messageSearch.generation++;messageSearch.keyword='';messageSearch.cursor=null;messageSearch.busy=false;messageSearch.seen.clear();$('message-search-form').reset();$('message-search-status').textContent='';$('message-search-results').replaceChildren();show($('message-search-more'),false);show($('message-search'),false);}
  async function searchMessages(more=false){
    if(messageSearch.busy||!state.user)return;const keyword=more?messageSearch.keyword:$('message-search-keyword').value.trim();if(!keyword)return;if(more&&!messageSearch.cursor)return;
    const user=state.user,generation=++messageSearch.generation;if(!more){messageSearch.keyword=keyword;messageSearch.cursor=null;messageSearch.seen.clear();$('message-search-results').replaceChildren();}messageSearch.busy=true;$('message-search-status').textContent='正在搜索…';show($('message-search-more'),false);
    try{const params=new URLSearchParams({keyword,limit:'20'});if(more){params.set('afterTime',messageSearch.cursor.createdAt);params.set('afterConversation',messageSearch.cursor.conversationId);params.set('afterMessage',messageSearch.cursor.messageId);}const items=await api('/api/messages/search?'+params);if(user!==state.user||generation!==messageSearch.generation)return;
      if(!Array.isArray(items)||items.length>20||items.some(x=>!x||typeof x.conversationId!=='string'||typeof x.messageId!=='string'||typeof x.senderSubjectId!=='string'||typeof x.content!=='string'||typeof x.createdAt!=='string'||!Number.isFinite(Date.parse(x.createdAt))))throw new Error('invalid results');
      for(const item of items){const key=JSON.stringify([item.conversationId,item.messageId]);if(messageSearch.seen.has(key))continue;messageSearch.seen.add(key);const button=document.createElement('button'),meta=document.createElement('span'),content=document.createElement('span');button.type='button';button.className='message-search-result';button.dataset.conversationId=item.conversationId;button.dataset.messageId=item.messageId;meta.className='message-search-meta';meta.textContent='会话 · '+new Date(item.createdAt).toLocaleString('zh-CN');content.className='message-search-content';content.textContent=item.content;content.title=item.content;button.append(meta,content);button.addEventListener('click',()=>{if(button.isConnected)void openMessageSearchResult(item,messageSearch.generation);});$('message-search-results').append(button);void labelSearchResult(item,meta,user,keyword);}
      messageSearch.cursor=items.length===20?items[items.length-1]:null;show($('message-search-more'),!!messageSearch.cursor);$('message-search-status').textContent=messageSearch.seen.size?'只显示你有权查看的 msgFlow 消息。':'没有找到可查看的消息。';
    }catch(error){if(user!==state.user||generation!==messageSearch.generation)return;$('message-search-results').replaceChildren();messageSearch.seen.clear();messageSearch.cursor=null;if(error.login)failure(error);else $('message-search-status').textContent='搜索暂不可用，请稍后重试。';}finally{if(generation===messageSearch.generation)messageSearch.busy=false;}
  }
  async function revalidateMessageSearch(){
    if(!state.user||messageSearch.busy||messageSearch.validating||!messageSearch.keyword||$('message-search').classList.contains('hidden'))return;
    const buttons=[...$('message-search-results').querySelectorAll('button.message-search-result')];if(!buttons.length)return;const user=state.user,generation=messageSearch.generation,keyword=messageSearch.keyword,expected=new Map(buttons.map(b=>[JSON.stringify([b.dataset.conversationId,b.dataset.messageId]),b.querySelector('.message-search-content').textContent]));let cursor=null,scanned=0;messageSearch.validating=true;
    try{while(expected.size&&scanned<buttons.length+100){const params=new URLSearchParams({keyword,limit:'20'});if(cursor){params.set('afterTime',cursor.createdAt);params.set('afterConversation',cursor.conversationId);params.set('afterMessage',cursor.messageId);}const items=await api('/api/messages/search?'+params);if(user!==state.user||generation!==messageSearch.generation)return;if(!Array.isArray(items)||items.length>20)throw new Error('invalid results');for(const item of items){if(!item||typeof item.conversationId!=='string'||typeof item.messageId!=='string'||typeof item.content!=='string'||typeof item.createdAt!=='string')throw new Error('invalid result');const key=JSON.stringify([item.conversationId,item.messageId]);if(expected.get(key)===item.content)expected.delete(key);}scanned+=items.length;if(items.length<20)break;cursor=items[items.length-1];}
      if(expected.size){$('message-search-results').replaceChildren();messageSearch.seen.clear();messageSearch.cursor=null;show($('message-search-more'),false);$('message-search-status').textContent='消息或权限已变化，请重新搜索。';}
    }catch(error){if(user!==state.user||generation!==messageSearch.generation)return;$('message-search-results').replaceChildren();messageSearch.seen.clear();messageSearch.cursor=null;show($('message-search-more'),false);if(error.login)failure(error);else $('message-search-status').textContent='暂时无法确认搜索结果，请重新搜索。';}finally{messageSearch.validating=false;}
  }
  async function labelSearchResult(item,label,user,keyword){let name='会话';try{const peer=await directLabel(item.conversationId);name=senderName(peer.subjectId,user.subjectId,peer);}catch(error){if(user!==state.user||keyword!==messageSearch.keyword||!label.isConnected)return;if(error.login){failure(error);return;}try{const group=await api('/api/group-conversations/'+encodeURIComponent(item.conversationId));if(typeof group?.name==='string'&&group.name.trim())name=group.name;}catch(groupError){if(user!==state.user||keyword!==messageSearch.keyword||!label.isConnected)return;if(groupError.login){failure(groupError);return;}}}if(user===state.user&&keyword===messageSearch.keyword&&label.isConnected){label.textContent=name+' · '+new Date(item.createdAt).toLocaleString('zh-CN');label.title=name;}}
  function parkDraftForSearch(){if($('draft').classList.contains('hidden'))return true;if(!canKeepWorkDraft()){notice('请先完成当前交接，再查看上下文。');return false;}if(!mayLeaveMessage(true))return false;if(!keepWorkDraft()){notice('草稿无法保存到当前标签页，请恢复浏览器存储后再搜索。');return false;}parkedWorkDraft=state.conversation;clearDraft();state.selected.clear();selectedLabel();drawMessages();renderParkedWorkDraft();return true;}
  async function openMessageSearchResult(item,generation){if(generation!==messageSearch.generation)return;if(!parkDraftForSearch())return;if(state.selected.size){notice('请先取消所选消息，再查看上下文。');return;}if(!await openConversation(item.conversationId,true,true))return;if(generation!==messageSearch.generation||state.conversation!==item.conversationId)return;if(state.selected.size||!$('draft').classList.contains('hidden')){notice('请先完成草稿或取消所选消息，再查看上下文。');return;}clearSource();closeMessageSearch();await showMessageContext(item.messageId);}
  $('open-message-search').addEventListener('click',()=>{if(!closeDirectory()||!closeAccount()||!closeGroup()||!parkDraftForSearch())return;closeGroupMembers();contacts.reset();show($('contacts'),false);closeMessageSearch();show($('message-search'),true);$('message-search-keyword').focus();});
  $('close-message-search').addEventListener('click',()=>{closeMessageSearch();$('open-message-search').focus();});
  $('message-search-form').addEventListener('submit',event=>{event.preventDefault();void searchMessages();});$('message-search-more').addEventListener('click',()=>void searchMessages(true));
  function cookie(name) {
    const pair = document.cookie.split('; ').find(item => item.startsWith(name + '='));
    return pair ? decodeURIComponent(pair.slice(name.length + 1)) : null;
  }
  async function api(path, options = {}) {
    const headers = { Accept: 'application/json', ...(options.headers || {}) };
    if (options.body) headers['Content-Type'] = 'application/json';
    if (!['GET','HEAD','OPTIONS','TRACE'].includes((options.method || 'GET').toUpperCase())) { const csrf = cookie('XSRF-TOKEN'); if (csrf) headers['X-CSRF-TOKEN'] = csrf; }
    const response = await fetch(path, { credentials: 'same-origin', cache: 'no-store', ...options, headers, signal: options.signal || AbortSignal.timeout(15000) });
    if (response.redirected || response.status === 401) { const error = new Error('登录已失效，请重新登录。'); error.login = true; throw error; }
    if (!response.ok) { const error = new Error(response.status === 404 ? '会话或消息不可访问，请刷新后重试。' : response.status === 403 ? '没有权限或安全校验已失效，请刷新页面后重试。' : '服务暂时不可用，请稍后重试。'); error.status = response.status; throw error; }
    if (response.status === 204) return null;
    if (!(response.headers.get('content-type') || '').includes('application/json')) { const error = new Error('请先登录工作空间。'); error.login = true; throw error; }
    return response.json();
  }
  let replyAvailable=false,replyTarget=null,replyReferences=new Map(),replyGeneration=0;
  let replyCapabilityKnown=false,replyCapabilityPending=false,replyCapabilityGeneration=0;
  async function loadReplyCapability(){
    const user=state.user;if(!user||replyCapabilityPending)return;
    const sequence=++replyCapabilityGeneration;replyCapabilityPending=true;
    try{
      const result=await api('/api/message-replies/capability');
      if(user!==state.user||sequence!==replyCapabilityGeneration)return;
      if(typeof result?.available!=='boolean')throw new Error('invalid capability');
      replyCapabilityKnown=true;replyAvailable=result.available;
      if(replyAvailable&&state.conversation&&!state.accessSuspended){
        const box=$('messages'),top=box.scrollTop,anchor=captureMessagePosition(box,new Set(state.items.map(item=>item.messageId)));
        drawMessages();restoreMessagePosition(box,anchor,top);
      }
    }catch(error){if(user===state.user&&sequence===replyCapabilityGeneration&&error.login)failure(error);}
    finally{if(sequence===replyCapabilityGeneration)replyCapabilityPending=false;}
  }
  function drawReplyTarget(){show($('reply-compose'),!!replyTarget);if(!replyTarget)return;const name=senderName(replyTarget.senderSubjectId,state.user?.subjectId,state.directPeer,state.senderNames);$('reply-compose-name').textContent='回复 '+name;$('reply-compose-name').title=name;$('reply-compose-content').textContent=replyTarget.content;$('reply-compose-content').title=replyTarget.content;}
  function selectReply(item){if(!replyAvailable||!state.conversation||state.accessSuspended)return;if(composer.busy()||composer.pending()){notice('请先处理尚未确认的消息。');return;}stopReplyRestore();replyTarget={messageId:item.messageId,senderSubjectId:item.senderSubjectId,content:item.content};drawReplyTarget();saveTabDrafts();$('message-input').focus();}
  $('cancel-reply').addEventListener('click',()=>{if(composer.busy()||composer.pending()){notice('请先处理尚未确认的消息。');return;}stopReplyRestore();replyTarget=null;drawReplyTarget();saveTabDrafts();$('message-input').focus();});
  async function loadReplyReferences(){if(!replyAvailable||!state.user||!state.conversation||state.accessSuspended||!state.items.length)return;const id=state.conversation,user=state.user,generation=state.generation,sequence=++replyGeneration,ids=state.items.map(x=>x.messageId);try{const pages=[];for(let i=0;i<ids.length;i+=100)pages.push(ids.slice(i,i+100));const results=await Promise.all(pages.map(messageIds=>api('/api/conversations/'+encodeURIComponent(id)+'/message-replies/references',{method:'POST',body:JSON.stringify({messageIds})})));if(user!==state.user||generation!==state.generation||id!==state.conversation||sequence!==replyGeneration)return;const wanted=new Set(ids),next=new Map();for(const page of results){if(!Array.isArray(page))throw new Error('invalid replies');for(const r of page){if(!r||!wanted.has(r.messageId)||next.has(r.messageId)||!(r.targetMessageId===null&&r.content===null&&r.senderSubjectId===null||typeof r.targetMessageId==='string'&&typeof r.content==='string'&&typeof r.senderSubjectId==='string'))throw new Error('invalid reply');next.set(r.messageId,r);}}replyReferences=next;drawReplyReferences();void loadVisibleSenderNames();}catch(error){if(user!==state.user||generation!==state.generation||id!==state.conversation||sequence!==replyGeneration)return;replyReferences.clear();drawReplyReferences();if(error.login)failure(error);}}
  function drawReplyReferences(){for(const row of $('messages').querySelectorAll('article.message')){const value=replyReferences.get(row.dataset.messageId),old=row.querySelector('.reply-reference');if(!value){old?.remove();continue;}const name=value.targetMessageId===null?'':senderName(value.senderSubjectId,state.user?.subjectId,state.directPeer,state.senderNames),label=value.targetMessageId===null?'原消息不可查看':'回复 '+name+'：'+value.content,key=JSON.stringify([value.targetMessageId,label]);if(old?.dataset.value===key)continue;const element=document.createElement(value.targetMessageId===null?'span':'button');if(value.targetMessageId!==null){element.type='button';element.addEventListener('click',()=>void showMessageContext(value.targetMessageId));}element.className='reply-reference';element.dataset.value=key;element.textContent=label;element.title=label;const body=row.querySelector('.message-body');body.before(element);old?.remove();}}
  let readStateAvailable=false,readStateKnown=false,readStatePending=false,readStateGeneration=0,readCountsGeneration=0,readMarkBusy=false,readMarkPending=false,lastReadMark=null;
  async function loadReadStateCapability(){const user=state.user;if(!user||readStatePending)return;const sequence=++readStateGeneration;readStatePending=true;try{const result=await api('/api/conversations/read-state/capability');if(user!==state.user||sequence!==readStateGeneration)return;if(typeof result?.available!=='boolean')throw new Error('invalid capability');readStateKnown=true;readStateAvailable=result.available;show($('open-unread'),readStateAvailable);if(readStateAvailable){void loadUnreadCounts();void markCurrentRead();}}catch(error){if(user===state.user&&sequence===readStateGeneration&&error.login)failure(error);}finally{if(sequence===readStateGeneration)readStatePending=false;}}
  function labelUnread(button,count){button.dataset.unreadCount=String(count);button.dataset.unread=count>0?(count>99?'99+':String(count)):'';button.setAttribute('aria-label',button.textContent+(button.dataset.draft==='true'?'，有未发送草稿':'')+(count>0?'，'+count+' 条未读消息':''));}
  async function loadUnreadCounts(){if(!readStateAvailable||!state.user)return;const user=state.user,generation=++readCountsGeneration,buttons=[...$('conversations').querySelectorAll('button')],ids=buttons.map(x=>x.dataset.conversationId);if(!ids.length)return;try{const pages=[];for(let i=0;i<ids.length;i+=100)pages.push(ids.slice(i,i+100));const results=await Promise.all(pages.map(conversationIds=>api('/api/conversations/read-state/counts',{method:'POST',body:JSON.stringify({conversationIds})})));const counts=Object.assign({},...results);if(user!==state.user||generation!==readCountsGeneration)return;for(const button of buttons){const count=counts?.[button.dataset.conversationId];if(button.isConnected&&Number.isSafeInteger(count)&&count>=0)labelUnread(button,count);}}catch(error){if(user===state.user&&error.login)failure(error);}}
  async function markCurrentRead(){const box=$('messages');if(!readStateAvailable||!state.user||!state.conversation||!state.items.length||state.browsingHistory||state.accessSuspended||document.visibilityState!=='visible'||box.scrollHeight-box.clientHeight-box.scrollTop>24)return;if(readMarkBusy){readMarkPending=true;return;}const user=state.user,generation=state.generation,id=state.conversation,messageId=state.items[0].messageId;if(lastReadMark?.user===user&&lastReadMark.generation===generation&&lastReadMark.id===id&&lastReadMark.messageId===messageId)return;readMarkBusy=true;try{await api('/api/conversations/read-state/'+encodeURIComponent(id)+'/read',{method:'POST',body:JSON.stringify({messageId})});if(user===state.user&&generation===state.generation){lastReadMark={user,generation,id,messageId};void loadUnreadCounts();void loadMentionCount();}}catch(error){if(user===state.user&&error.login)failure(error);}finally{readMarkBusy=false;const pending=readMarkPending;readMarkPending=false;if(pending||(user===state.user&&generation===state.generation&&state.items[0]?.messageId!==messageId))void markCurrentRead();}}
  const unreadInbox={generation:0,busy:false,checking:false,cursor:null,seen:new Set()};
  function clearUnreadInbox(){unreadInbox.generation++;unreadInbox.busy=false;unreadInbox.checking=false;unreadInbox.cursor=null;unreadInbox.seen.clear();$('unread-results').replaceChildren();$('unread-status').textContent='';show($('more-unread'),false);}
  async function labelUnreadEntry(button,id,user,generation){let label='#  '+id;try{const peer=await directLabel(id);label=senderName(peer.subjectId,user.subjectId,peer);}catch(error){if(error.login){if(user===state.user)failure(error);return;}try{const group=await api('/api/group-conversations/'+encodeURIComponent(id));if(typeof group?.name==='string'&&group.name.trim())label=group.name;}catch(groupError){if(groupError.login&&user===state.user)failure(groupError);}}if(user===state.user&&generation===unreadInbox.generation&&button.isConnected){const name=button.querySelector('strong');name.textContent=label;name.title=label;}}
  function appendUnreadEntry(item,user,generation,prepend=false){if(unreadInbox.seen.has(item.conversationId))return;unreadInbox.seen.add(item.conversationId);const button=document.createElement('button'),name=document.createElement('strong'),count=document.createElement('span');button.type='button';button.className='person-button';button.dataset.conversationId=item.conversationId;name.textContent='#  '+item.conversationId;name.title=name.textContent;count.textContent=item.count+' 条未读消息';button.append(name,count);button.addEventListener('click',()=>{void (async()=>{if(await openConversation(item.conversationId))$('unread-dialog').close();})();});if(prepend)$('unread-results').prepend(button);else $('unread-results').append(button);void labelUnreadEntry(button,item.conversationId,user,generation);}
  async function loadUnreadPage(reset=false){if(!state.user||!$('unread-dialog').open||unreadInbox.busy||(!reset&&!unreadInbox.cursor))return;if(reset)clearUnreadInbox();const user=state.user,generation=unreadInbox.generation,cursor=unreadInbox.cursor;unreadInbox.busy=true;$('refresh-unread').disabled=true;show($('more-unread'),false);$('unread-status').textContent='正在加载…';
    try{const params=new URLSearchParams({limit:'20'});if(cursor){params.set('before',cursor.latestAt);params.set('afterConversation',cursor.conversationId);}const items=await api('/api/conversations/read-state/unread?'+params);if(user!==state.user||generation!==unreadInbox.generation||!$('unread-dialog').open)return;if(!Array.isArray(items)||items.length>20||items.some(x=>!x||typeof x.conversationId!=='string'||!x.conversationId||!Number.isSafeInteger(x.count)||x.count<1||typeof x.latestAt!=='string'||!Number.isFinite(Date.parse(x.latestAt))))throw new Error('invalid unread list');
      for(const item of items)appendUnreadEntry(item,user,generation);
      unreadInbox.cursor=items.length===20?items[items.length-1]:null;show($('more-unread'),!!unreadInbox.cursor);$('unread-status').textContent=unreadInbox.seen.size?'选择会话查看消息。':'没有未读消息。';
    }catch(error){if(user!==state.user||generation!==unreadInbox.generation)return;clearUnreadInbox();if(error.login)failure(error);else $('unread-status').textContent='暂时无法获取未读消息，请刷新重试。';}finally{if(generation===unreadInbox.generation)unreadInbox.busy=false;$('refresh-unread').disabled=false;}}
  async function revalidateUnreadInbox(){if(!state.user||!$('unread-dialog').open||unreadInbox.busy||unreadInbox.checking)return;const user=state.user,generation=unreadInbox.generation;unreadInbox.checking=true;try{
    const latest=await api('/api/conversations/read-state/unread?limit=20');if(user!==state.user||generation!==unreadInbox.generation)return;if(!Array.isArray(latest)||latest.length>20||latest.some(x=>!x||typeof x.conversationId!=='string'||!x.conversationId||!Number.isSafeInteger(x.count)||x.count<1||typeof x.latestAt!=='string'||!Number.isFinite(Date.parse(x.latestAt))))throw new Error('invalid unread list');
    const buttons=[...$('unread-results').querySelectorAll('button')],ids=[...new Set([...buttons.map(b=>b.dataset.conversationId),...latest.map(x=>x.conversationId)])],counts=Object.create(null);for(let i=0;i<ids.length;i+=100){const page=await api('/api/conversations/read-state/counts',{method:'POST',body:JSON.stringify({conversationIds:ids.slice(i,i+100)})});if(user!==state.user||generation!==unreadInbox.generation)return;Object.assign(counts,page);}
    for(const button of buttons){const count=counts[button.dataset.conversationId];if(!Number.isSafeInteger(count)||count<1){button.remove();unreadInbox.seen.delete(button.dataset.conversationId);}else button.querySelector('span').textContent=count+' 条未读消息';}
    const hasNew=latest.some(item=>!unreadInbox.seen.has(item.conversationId)&&Number.isSafeInteger(counts[item.conversationId])&&counts[item.conversationId]>0);
    for(const item of [...latest].reverse()){const count=counts[item.conversationId];if(Number.isSafeInteger(count)&&count>0)appendUnreadEntry({...item,count},user,generation,true);}
    if(!unreadInbox.cursor&&hasNew&&latest.length===20){unreadInbox.cursor=latest[latest.length-1];show($('more-unread'),true);}$('unread-status').textContent=unreadInbox.seen.size?'选择会话查看消息。':'没有未读消息。';
   }catch(error){if(user===state.user&&generation===unreadInbox.generation){clearUnreadInbox();if(error.login)failure(error);else $('unread-status').textContent='暂时无法确认未读消息，请刷新重试。';}}finally{if(generation===unreadInbox.generation)unreadInbox.checking=false;}}
  $('open-unread').addEventListener('click',()=>{if(!$('unread-dialog').open){$('unread-dialog').showModal();void loadUnreadPage(true);}});
  $('close-unread').addEventListener('click',()=>$('unread-dialog').close());$('unread-dialog').addEventListener('close',()=>{clearUnreadInbox();$('open-unread').focus();});
  $('refresh-unread').addEventListener('click',()=>void loadUnreadPage(true));$('more-unread').addEventListener('click',()=>void loadUnreadPage());
  let pickerOrigin=null,handoffReferenceOrigin=null,pickerGeneration=0,pickerCursor=null,pickerQuery=null,requirementLinksAvailable=false,requirementLinkBusy=false;
  let pickerCapabilityKnown=false,pickerCapabilityPending=false,pickerCapabilityGeneration=0;
  function browserStorage(name){return {get length(){return window[name].length;},key:index=>window[name].key(index),getItem:key=>window[name].getItem(key),setItem:(key,value)=>window[name].setItem(key,value),removeItem:key=>window[name].removeItem(key)};}
  const directRecovery=createDurableDirectRecovery({persistent:browserStorage('localStorage'),session:browserStorage('sessionStorage'),current:()=>state.user,origin:()=>pickerOrigin});
  const requirementRecovery=createDirectRecovery({store:{getItem:()=>sessionStorage.getItem('msgflow:requirement-create-recovery'),setItem:(_key,value)=>sessionStorage.setItem('msgflow:requirement-create-recovery',value)},current:()=>state.user,origin:()=>pickerOrigin});
  function directRecoveryKey(item){return JSON.stringify([item.tenant,item.project,item.workItemId]);}
  function selectedDirectRecovery(){return directRecovery.list().find(item=>directRecoveryKey(item)===$('direct-recovery-select').value);}
  function updateDirectRecoveryLink(){const item=selectedDirectRecovery(),link=$('direct-recovery-link');show($('direct-recovery-source'),!!item?.source);if(item){link.href=devflowReference(pickerOrigin,'work-item',item.tenant,item.project,item.workItemId);$('direct-recovery-select').title=`${item.tenant} / ${item.project} / ${item.workItemId}`;}else{link.removeAttribute('href');$('direct-recovery-select').title='';}}
  function renderDirectRecovery(){const records=directRecovery.list(),select=$('direct-recovery-select'),previous=select.value;show($('direct-recovery'),records.length>0);$('direct-recovery-label').textContent=records.length?`待核对工作项（${records.length}）`:'';select.replaceChildren();for(const item of records){const option=document.createElement('option');option.value=directRecoveryKey(item);option.textContent=`${item.workItemId.slice(0,8)} · ${item.project} · ${item.tenant}`;select.append(option);}if(records.some(item=>directRecoveryKey(item)===previous))select.value=previous;updateDirectRecoveryLink();renderRequirementRecovery();}
  window.addEventListener('storage',event=>{if(state.user&&(event.key===null||event.key?.startsWith('msgflow:direct-create:v2:')))renderDirectRecovery();});
  function selectedRequirementRecovery(){return requirementRecovery.list().find(item=>directRecoveryKey(item)===$('requirement-recovery-select').value);}
  function renderRequirementRecovery(){const records=requirementRecovery.list(),select=$('requirement-recovery-select'),previous=select.value;show($('requirement-recovery'),records.length>0);$('requirement-recovery-label').textContent=records.length?`待核对需求（${records.length}）`:'';select.replaceChildren();for(const item of records){const option=document.createElement('option');option.value=directRecoveryKey(item);option.textContent=`${item.workItemId.slice(0,8)} · ${item.project} · ${item.tenant}`;select.append(option);}if(records.some(item=>directRecoveryKey(item)===previous))select.value=previous;updateRequirementRecoveryLink();}
  function updateRequirementRecoveryLink(){const item=selectedRequirementRecovery(),anchor=$('requirement-recovery-link');show($('requirement-recovery-source'),!!item?.source);show($('requirement-recovery-retry'),!!item?.source);if(item){anchor.href=devflowReference(pickerOrigin,'requirement',item.tenant,item.project,item.workItemId);$('requirement-recovery-select').title=`${item.tenant} / ${item.project} / ${item.workItemId}`;}else{anchor.removeAttribute('href');$('requirement-recovery-select').title='';}}
  $('requirement-recovery-select').addEventListener('change',updateRequirementRecoveryLink);
  $('requirement-recovery-source').addEventListener('click',()=>{const source=selectedRequirementRecovery()?.source;if(source&&Array.isArray(source.messageIds))void openSourceReference({kind:'source',conversationId:source.conversation,messageIds:[...source.messageIds]});});
  $('requirement-recovery-retry').addEventListener('click',()=>{const item=selectedRequirementRecovery();if(item?.source)openRequirementSource({kind:'requirement-retry',tenant:item.tenant,project:item.project,id:item.workItemId});});
  $('forget-requirement-recovery').addEventListener('click',()=>{const item=selectedRequirementRecovery();if(item)requirementRecovery.forget(item);renderRequirementRecovery();});
  $('direct-recovery-select').addEventListener('change',updateDirectRecoveryLink);
  $('direct-recovery-source').addEventListener('click',()=>{void (async()=>{
    const item=selectedDirectRecovery(),user=state.user,source=item?.source;if(!source||!user)return;
    if(!Array.isArray(source.messageIds)){if(await openConversation(source.conversation)&&state.user===user&&state.conversation===source.conversation&&!state.accessSuspended)await showMessageContext(source.messageId);return;}
    if(state.conversation===source.conversation&&(state.selected.size||!$('draft').classList.contains('hidden'))){notice('请先完成草稿或取消所选消息，再查看原讨论。');return;}
    let generation=state.generation;const ids=source.messageIds;
    try{
      const previews=await loadSourceDetails(source.conversation,ids);
      if(user!==state.user||generation!==state.generation||directRecoveryKey(selectedDirectRecovery()||{})!==directRecoveryKey(item))return;
      if(!Array.isArray(previews)||previews.length!==ids.length||previews.some((value,i)=>!value||value.messageId!==ids[i]))throw new Error('invalid source');
      if(state.conversation===source.conversation&&(state.selected.size||!$('draft').classList.contains('hidden'))){notice('请先完成草稿或取消所选消息，再查看原讨论。');return;}
      const opening=openConversation(source.conversation);generation=state.generation;
      if(!await opening||user!==state.user||generation!==state.generation||state.conversation!==source.conversation||state.accessSuspended)return;
      drawSourceMessages(previews);state.sourceLink={kind:'source',recovery:true,conversationId:source.conversation,messageIds:[...ids]};$('linked-source-title').textContent='待核对的原讨论';show($('source-recreate-draft'),workflowAvailable);show($('linked-source'),true);show($('card-retry-area'),false);notice('');
    }catch(error){if(user!==state.user||generation!==state.generation)return;if(error.login)failure(error);else notice(error.status===403||error.status===404?'无法查看原讨论，请确认会话和消息权限。':'原讨论暂不可用，请稍后重试。');}
  })();});
  $('forget-direct-recovery').addEventListener('click',()=>{const item=selectedDirectRecovery();if(item)directRecovery.forget(item);renderDirectRecovery();});
  async function loadHandoffReferenceOrigin(){const user=state.user;try{const capability=await api('/api/discussion-grants/capability');if(user!==state.user)return;const origin=new URL(capability.productOrigin);if(origin.protocol!=='https:'||origin.username||origin.password||origin.pathname!=='/'||origin.search||origin.hash)throw new Error('invalid origin');handoffReferenceOrigin=origin.origin;}catch(error){if(user!==state.user)return;handoffReferenceOrigin=null;if(error.login)failure(error);}}
  let directoryGeneration=0,directoryKey='',tenantCursor=null,projectCursor=null,invitedCursor=null,pickerMode='search',directRequirementSource=null;
  let directPublicationItem=null;
  const directPublication=createDirectPublication({send:async(key,request)=>{try{return await api('/api/devflow/open/discussions/publish',{method:'POST',headers:{'X-DevFlow-Api-Key':key},body:JSON.stringify(request)});}catch(error){if(error.login)failure(error);throw error;}},onChange:result=>{
    show($('devflow-direct-publish-retry'),result.phase==='uncertain');
    if(result.phase==='idle')return;
    $('devflow-create-status').textContent=result.phase==='sending'?'工作项已关联，正在发送到会话…':result.phase==='sent'?'工作项已关联并发送到会话。':'工作项已关联，发送结果未确认，可重试发送。';
    if(result.phase==='sent'&&directPublicationItem){const record=directRecovery.list().find(x=>x.tenant===directPublicationItem.tenant&&x.project===directPublicationItem.project&&x.workItemId===directPublicationItem.workItemId);if(record)directRecovery.forget(record);renderDirectRecovery();void refreshMessages();}
  }});
  $('devflow-direct-publish-retry').addEventListener('click',()=>{void directPublication.retry();});
  const directCreate=createDiscussionCreate({makeId:()=>openApiPending.id,send:async(key,request)=>{try{return await api('/api/devflow/open/discussions/confirm',{method:'POST',headers:{'X-DevFlow-Api-Key':key},body:JSON.stringify(request)});}catch(error){if(error.login)failure(error);throw error;}},onChange:renderDirectCreate,
    onPending:item=>{const source=openApiPending&&{conversation:openApiPending.conversation,messageIds:[...openApiPending.messageIds]};if(!directRecovery.record({...item,source}))notice('无法保存工作项核对入口，请保留此页面。');else if(directRecovery.lastMode()==='session')notice('工作项核对入口只能保留在当前标签页，请勿关闭。');renderDirectRecovery();},
    onLinked:item=>{directPublicationItem=item;}});
  const directRequirement=createRequirementFromDiscussion({makeId:()=>crypto.randomUUID(),
    onPending:item=>{if(!requirementRecovery.record({tenant:item.tenant,project:item.project,workItemId:item.id,source:item.source}))notice('无法保存需求核对入口，请保留此页面。');renderRequirementRecovery();},
    onLinked:item=>{const record=requirementRecovery.list().find(x=>x.tenant===item.tenant&&x.project===item.project&&x.workItemId===item.id);if(record)requirementRecovery.forget(record);renderRequirementRecovery();},
    verifyMessages:async(conversation,ids)=>{const values=await loadSourceDetails(conversation,ids);if(!Array.isArray(values)||values.length!==ids.length||values.some((item,i)=>!item||item.messageId!==ids[i]))throw new Error('Invalid messages');},
    create:(key,body)=>api('/api/devflow/open/requirements/create',{method:'POST',headers:{'X-DevFlow-Api-Key':key},body:JSON.stringify(body)}),
    link:(key,body)=>api('/api/devflow/open/requirements/discussion-source/link',{method:'POST',headers:{'X-DevFlow-Api-Key':key},body:JSON.stringify(body)}),
    onChange:result=>{
      if(!['create','requirement-create'].includes(pickerMode)||$('devflow-create-type').value!=='REQUIREMENT')return;
      const locked=result.phase!=='idle';for(const id of ['devflow-key','devflow-load-tenants','devflow-tenant','devflow-project','devflow-more-tenants','devflow-more-projects','devflow-load-invited','devflow-more-invited','devflow-create-title','devflow-create-type'])$(id).disabled=locked;
      $('devflow-create-submit').disabled=['sending','linked','conflict'].includes(result.phase);$('devflow-create-submit').textContent=locked?'重试创建并关联':'创建并关联';show($('devflow-create-submit'),result.phase!=='linked');
      $('devflow-create-status').textContent=result.phase==='sending'?'正在创建并关联需求…':result.phase==='linked'?'需求已创建并关联原讨论。':result.phase==='denied'?'密钥无效或没有需求编辑权限，请核对需求后重新操作。':result.phase==='unavailable'?'所选消息已不可访问，请核对需求后重新操作。':result.phase==='conflict'?'请求冲突，请在 DevFlow 核对需求。':result.phase==='uncertain'?'结果未确认，请保留页面并原样重试。':'';
      if(locked&&result.id)$('devflow-create-status').textContent+=' 需求标识：'+result.id;
      show($('devflow-create-link'),!!result.id&&result.phase!=='sending');if(result.id&&result.phase!=='sending'){$('devflow-create-link').href=devflowReference(pickerOrigin,'requirement',selectedDevFlowProject().tenant,selectedDevFlowProject().project,result.id);$('devflow-create-link').textContent=result.phase==='linked'?'在 DevFlow 查看':'在 DevFlow 核对';}
      if(result.phase==='linked'){show($('open-api-create'),false);show($('open-api-create-requirement'),false);show($('open-api-handoff-link'),false);openApiPhase='completed';$('handoff-status').textContent='需求已创建并关联原讨论。';}
    }});
  function renderDirectCreate(result){
    const locked=['sending','uncertain','pending','conflict','linked'].includes(result.phase);
    if(locked)show($('open-api-handoff-link'),false);
    for(const id of ['devflow-key','devflow-load-tenants','devflow-tenant','devflow-project','devflow-more-tenants','devflow-more-projects','devflow-load-invited','devflow-more-invited','devflow-create-title','devflow-create-type'])$(id).disabled=locked;
    $('devflow-create-submit').disabled=['sending','conflict','linked'].includes(result.phase);show($('devflow-create-submit'),result.phase!=='linked');$('devflow-create-submit').textContent=['uncertain','pending'].includes(result.phase)?'重试关联':'创建并关联';
    $('devflow-create-status').textContent=result.phase==='sending'?'正在创建…':result.phase==='uncertain'?'结果未确认，请保留页面并原样重试。':result.phase==='pending'?'工作项已创建，关联尚未确认，请重试。':result.phase==='conflict'?'请求冲突，请在 DevFlow 中核对后重新操作。':result.phase==='linked'?'工作项已创建并关联原讨论。':'';
    if(['uncertain','pending','conflict'].includes(result.phase)&&result.workItemId)$('devflow-create-status').textContent+=' 工作项标识：'+result.workItemId;
    const canReview=!!result.workItemId&&['uncertain','pending','conflict','linked'].includes(result.phase);show($('devflow-create-link'),canReview);
    if(canReview){$('devflow-create-link').href=devflowReference(pickerOrigin,'work-item',selectedDevFlowProject().tenant,selectedDevFlowProject().project,result.workItemId);$('devflow-create-link').textContent=result.phase==='linked'?'在 DevFlow 查看':'在 DevFlow 核对';}
    if(result.phase==='linked'){show($('open-api-create'),false);show($('open-api-handoff-link'),false);openApiPhase='completed';$('handoff-status').textContent='工作项已创建并关联原讨论。';if(directPublication.state().phase==='idle'&&openApiPending&&directPublicationItem)void directPublication.start({key:$('devflow-key').value,...directPublicationItem,grantId:openApiPending.id,secret:openApiPending.secret});}
  }
  function resetDirectory(){for(const option of $('devflow-kind').options)option.disabled=true;$('devflow-create-submit').dataset.allowed='false';$('devflow-kind').dataset.requirementWrite='false';directoryGeneration++;directoryKey='';tenantCursor=null;projectCursor=null;invitedCursor=null;for(const [id,label] of [['devflow-tenant','请选择租户'],['devflow-project','请选择项目']])$(id).replaceChildren(new Option(label,''));for(const id of ['devflow-more-tenants','devflow-more-projects','devflow-load-invited','devflow-more-invited'])show($(id),false);$('devflow-directory-status').textContent='';$('devflow-identity').textContent='';}
  function clearPickerResults(){pickerGeneration++;pickerCursor=null;pickerQuery=null;$('devflow-results').replaceChildren();$('devflow-search-status').textContent='';show($('devflow-more'),false);}
  function closeDevFlowPicker(force=false){if(!force&&(requirementLinkBusy||directRequirement.state().phase==='sending'||directCreate.state().phase==='sending'||directPublication.state().phase==='sending'))return false;if(!force&&directPublication.state().phase==='uncertain'&&!window.confirm('发送结果尚未确认，关闭后不能在此重试。是否继续？'))return false;if(!force&&directRequirement.hasPending()&&!window.confirm('需求创建或关联结果尚未确认，关闭后请在 DevFlow 核对。是否继续？'))return false;if(!force&&directCreate.hasPending()&&!window.confirm('创建或关联结果尚未确认，关闭后需到 DevFlow 核对。是否继续？'))return false;const completed=!force&&state.conversation&&((pickerMode==='create'&&(directPublication.state().phase==='sent'||directRequirement.state().phase==='linked')&&openApiPending?.conversation===state.conversation)||(pickerMode==='requirement-create'&&directRequirement.state().phase==='linked'&&directRequirementSource?.conversation===state.conversation));if(directCreate.hasPending()){show($('open-api-create'),false);$('handoff-status').textContent='创建结果未确认，请在 DevFlow 核对后再操作。';}directRequirement.reset();directCreate.reset();directPublication.reset();directPublicationItem=null;clearPickerResults();resetDirectory();$('devflow-key').value='';pickerMode='search';directRequirementSource=null;for(const option of $('devflow-create-type').options)option.disabled=false;$('devflow-picker-title').textContent='引用研发事项';show($('devflow-search-controls'),true);show($('devflow-create-controls'),false);if($('devflow-picker').open)$('devflow-picker').close();if(completed){historyEpoch++;state.selected.clear();selectedLabel();clearDraft();void refreshMessages(true,true);}return true;}
  async function loadDevFlowDirectory(kind,more=false){
    const key=$('devflow-key').value,tenant=$('devflow-tenant').value;
    if(!/^dfk_[A-Za-z0-9_-]{43}$/.test(key)){resetDirectory();$('devflow-directory-status').textContent='请输入有效的 DevFlow API 密钥。';return;}
    if(kind==='projects'&&(!tenant||key!==directoryKey))return;
    if(kind==='tenants'&&!more){resetDirectory();directoryKey=key;clearPickerResults();}
    if(key!==directoryKey)return;
    const generation=++directoryGeneration,conversation=state.conversation,user=state.user,cursor=more?(kind==='tenants'?tenantCursor:projectCursor):null;
    if(kind==='projects'&&!more){$('devflow-project').replaceChildren(new Option('请选择项目',''));projectCursor=null;show($('devflow-more-projects'),false);clearPickerResults();}
    $('devflow-directory-status').textContent='正在读取…';
    try{
      if(kind==='tenants'&&!more){
        const identity=await api('/api/devflow/open/me',{method:'POST',headers:{'X-DevFlow-Api-Key':key}});
        if(generation!==directoryGeneration||state.user!==user||state.conversation!==conversation||!$('devflow-picker').open||$('devflow-key').value!==key)return;
        if(!identity||typeof identity.username!=='string'||!Array.isArray(identity.scopes))throw new Error('invalid identity');
        const names={'work-items:read':'查看工作项','work-items:write':'创建工作项','requirements:read':'需求','requirements:write':'编辑需求','test-cases:read':'测试用例'};
        $('devflow-identity').textContent='DevFlow 账号：'+identity.username+' · 授权：'+identity.scopes.map(s=>names[s]||s).join('、');
        $('devflow-create-submit').dataset.allowed=identity.scopes.includes('work-items:write')?'true':'false';
        $('devflow-kind').dataset.requirementWrite=identity.scopes.includes('requirements:write')?'true':'false';
        $('devflow-create-type').querySelector('option[value="REQUIREMENT"]').disabled=!requirementLinksAvailable||!identity.scopes.includes('requirements:write')||!identity.scopes.includes('requirements:read');
        const scopes={'work-items':'work-items:read','requirements':'requirements:read','test-cases':'test-cases:read'};
        for(const option of $('devflow-kind').options)option.disabled=option.value==='all'?!Object.values(scopes).some(scope=>identity.scopes.includes(scope)):!identity.scopes.includes(scopes[option.value]);
        if($('devflow-kind').selectedOptions[0]?.disabled)$('devflow-kind').value=[...$('devflow-kind').options].find(option=>!option.disabled)?.value || '';
      }
      const result=await api('/api/devflow/open/'+kind,{method:'POST',headers:{'X-DevFlow-Api-Key':key},body:JSON.stringify({tenant:kind==='projects'?tenant:null,after:cursor})});
      if(generation!==directoryGeneration||state.user!==user||state.conversation!==conversation||!$('devflow-picker').open||$('devflow-key').value!==key||(kind==='projects'&&$('devflow-tenant').value!==tenant))return;
      if(!result||!Array.isArray(result.items)||result.items.length>50)throw new Error('invalid');
      const select=$(kind==='tenants'?'devflow-tenant':'devflow-project');for(const item of result.items){if(!item||typeof item.id!=='string'||typeof item.name!=='string')throw new Error('invalid');select.add(new Option(item.name,item.id));}
      if(kind==='tenants')tenantCursor=result.nextCursor||null;else projectCursor=result.nextCursor||null;
      show($(kind==='tenants'?'devflow-more-tenants':'devflow-more-projects'),!!result.nextCursor);
      if(kind==='projects')show($('devflow-load-invited'),true);
      $('devflow-directory-status').textContent=result.incomplete?'列表可能不完整，请联系管理员。':result.items.length?'':result.nextCursor?'本页无结果，可继续加载。':'没有可访问的'+(kind==='tenants'?'租户。':'项目。');
    }catch(error){if(generation!==directoryGeneration)return;$('devflow-directory-status').textContent=error.status===424?'密钥无效、已过期或没有访问权限。':'读取失败，请检查连接后重试。';if(error.login)failure(error);}
  }
  $('devflow-key').addEventListener('input',()=>{resetDirectory();clearPickerResults();});
  $('devflow-load-tenants').addEventListener('click',()=>{void loadDevFlowDirectory('tenants');});
  $('devflow-more-tenants').addEventListener('click',()=>{if(tenantCursor)void loadDevFlowDirectory('tenants',true);});
  $('devflow-tenant').addEventListener('change',()=>{directoryGeneration++;clearPickerResults();$('devflow-project').replaceChildren(new Option('请选择项目',''));projectCursor=null;invitedCursor=null;for(const id of ['devflow-more-projects','devflow-load-invited','devflow-more-invited'])show($(id),false);if($('devflow-tenant').value)void loadDevFlowDirectory('projects');});
  $('devflow-project').addEventListener('change',clearPickerResults);
  $('devflow-more-projects').addEventListener('click',()=>{if(projectCursor)void loadDevFlowDirectory('projects',true);});
  async function loadInvitedProjects(more=false){
    const key=$('devflow-key').value,home=$('devflow-tenant').value;if(!home||key!==directoryKey)return;
    const generation=++directoryGeneration,user=state.user,conversation=state.conversation,after=more?invitedCursor:null;
    if(!more){for(const option of [...$('devflow-project').options])if(option.dataset.invited==='true')option.remove();invitedCursor=null;show($('devflow-more-invited'),false);clearPickerResults();}
    $('devflow-directory-status').textContent='正在读取受邀项目…';
    try{
      const result=await api('/api/devflow/open/invited-projects',{method:'POST',headers:{'X-DevFlow-Api-Key':key},body:JSON.stringify({tenant:home,after})});
      if(generation!==directoryGeneration||state.user!==user||state.conversation!==conversation||!$('devflow-picker').open||$('devflow-key').value!==key||$('devflow-tenant').value!==home)return;
      if(!result||!Array.isArray(result.items)||result.items.length>50)throw new Error('invalid');
      for(const item of result.items){if(!item||typeof item.tenant!=='string'||typeof item.id!=='string'||typeof item.name!=='string')throw new Error('invalid');const option=new Option(item.name+' · '+item.tenant,item.tenant+'/'+item.id);option.dataset.invited='true';option.dataset.tenant=item.tenant;option.dataset.project=item.id;$('devflow-project').add(option);}
      invitedCursor=result.nextCursor||null;show($('devflow-more-invited'),!!invitedCursor);$('devflow-directory-status').textContent=result.items.length?'':invitedCursor?'本页无受邀项目，可继续加载。':'暂无受邀项目。';
    }catch(error){if(generation!==directoryGeneration)return;$('devflow-directory-status').textContent=error.status===424?'密钥无效、已过期或没有访问权限。':'读取受邀项目失败，请稍后重试。';if(error.login)failure(error);}
  }
  $('devflow-load-invited').addEventListener('click',()=>{void loadInvitedProjects();});
  $('devflow-more-invited').addEventListener('click',()=>{if(invitedCursor)void loadInvitedProjects(true);});
  function selectedDevFlowProject(){const option=$('devflow-project').selectedOptions[0];return {tenant:option?.dataset.tenant||$('devflow-tenant').value.trim(),project:option?.dataset.project||$('devflow-project').value.trim()};}
  async function loadPickerCapability(){
    const user=state.user;if(!user||pickerCapabilityPending)return;
    const sequence=++pickerCapabilityGeneration;pickerCapabilityPending=true;
    try{
      const result=await api('/api/devflow/open/capability');
      if(state.user!==user||sequence!==pickerCapabilityGeneration)return;
      if(typeof result?.available!=='boolean')throw new Error('invalid capability');
      if(!result.available){pickerCapabilityKnown=true;pickerOrigin=null;show($('open-devflow-picker'),false);renderDirectRecovery();return;}
      const url=new URL(result.origin);
      if(url.username||url.password||url.pathname!=='/'||url.search||url.hash||!(url.protocol==='https:'||url.protocol==='http:'&&['localhost','127.0.0.1','[::1]'].includes(url.hostname)))throw new Error('invalid origin');
      pickerCapabilityKnown=true;pickerOrigin=url.origin;show($('open-devflow-picker'),true);renderDirectRecovery();
      try{const capability=await api('/api/devflow/open/requirements/discussion-source/capability');if(state.user===user&&sequence===pickerCapabilityGeneration){requirementLinksAvailable=capability?.available===true;selectedLabel();if(!$('draft').classList.contains('hidden')&&!recoveredDraft&&openApiPhase==='idle'&&openApiSelection.length)show($('open-api-create-requirement'),requirementLinksAvailable);}}catch(error){if(state.user===user&&sequence===pickerCapabilityGeneration){requirementLinksAvailable=false;selectedLabel();show($('open-api-create-requirement'),false);if(error.login)failure(error);}}
    }catch(error){
      if(state.user!==user||sequence!==pickerCapabilityGeneration)return;
      pickerCapabilityKnown=error.status===404;pickerOrigin=null;show($('open-devflow-picker'),false);renderDirectRecovery();if(error.login)failure(error);
    }finally{if(sequence===pickerCapabilityGeneration)pickerCapabilityPending=false;}
  }
  $('open-devflow-picker').addEventListener('click',()=>{if(!state.conversation||state.accessSuspended||state.accessCheck||composer.busy()||composer.pending()){notice('请先选择可访问的会话，并处理待确认的消息。');return;}if(!closeDevFlowPicker())return;$('devflow-picker').showModal();$('devflow-key').focus();});
  $('close-devflow-picker').addEventListener('click',()=>closeDevFlowPicker());
  $('devflow-picker').addEventListener('cancel',event=>{event.preventDefault();closeDevFlowPicker();});
  $('devflow-create-submit').addEventListener('click',()=>{
    if(!['create','requirement-create'].includes(pickerMode)||state.accessSuspended||state.accessCheck)return;
    const key=$('devflow-key').value,{tenant,project}=selectedDevFlowProject(),title=$('devflow-create-title').value.trim();
    if($('devflow-create-type').value==='REQUIREMENT'){
      const source=pickerMode==='requirement-create'?directRequirementSource:openApiPending;if(!source)return;
      if(!directRequirement.hasPending()&&(key!==directoryKey||$('devflow-create-type').selectedOptions[0]?.disabled||!tenant||!project||!title)){$('devflow-create-status').textContent='请使用有需求读写权限的密钥，选择项目并填写标题。';return;}
      if(!directRequirement.hasPending()&&!prepareWorkSubmission()){$('devflow-create-status').textContent='无法清除已保存的草稿，请恢复浏览器存储后重试。';return;}void directRequirement.submit({key,tenant,project,title,description:source.text,conversation:source.conversation,messageIds:source.messageIds});return;
    }
    if(!openApiPending)return;
    if(!directCreate.hasPending()&&(key!==directoryKey||$('devflow-create-submit').dataset.allowed!=='true'||!tenant||!project||!title)){$('devflow-create-status').textContent='请使用有创建权限的密钥，选择项目并填写标题。';return;}
    void directCreate.submit({key,tenant,project,grantId:openApiPending.id,secret:openApiPending.secret,title,type:$('devflow-create-type').value,description:openApiPending.text});
  });
  async function searchDevFlow(more=false){
    const key=$('devflow-key').value,{tenant,project}=selectedDevFlowProject(),query=$('devflow-query').value.trim(),kind=$('devflow-kind').value;
    if(!kind||$('devflow-kind').selectedOptions[0]?.disabled){$('devflow-search-status').textContent='该密钥没有此类对象的读取权限。';return;}
    if(!pickerOrigin||!state.conversation||key!==directoryKey||!/^dfk_[A-Za-z0-9_-]{43}$/.test(key)||!tenant||!project||!query){$('devflow-search-status').textContent='请填写有效的密钥、选择租户和项目并输入搜索内容。';return;}
    const identity=JSON.stringify([tenant,project,query,kind]);if(more&&identity!==pickerQuery)return;
    const generation=++pickerGeneration,conversation=state.conversation,user=state.user;const kinds=kind==='all'?[...$('devflow-kind').options].filter(option=>option.value!=='all'&&!option.disabled).map(option=>option.value):[kind];const cursors=more?pickerCursor:Object.fromEntries(kinds.map(k=>[k,null]));if(!more)$('devflow-results').replaceChildren();pickerQuery=identity;show($('devflow-more'),false);$('devflow-search-status').textContent='正在搜索…';
    try{const pages=await Promise.all(Object.entries(cursors||{}).map(async([type,cursor])=>{const body={tenant,project,query};if(cursor)body[type==='work-items'?'before':'after']=cursor;return [type,await api('/api/devflow/open/'+type+'/search',{method:'POST',headers:{'X-DevFlow-Api-Key':key},body:JSON.stringify(body)})];}));
      if(generation!==pickerGeneration||state.conversation!==conversation||state.user!==user||!$('devflow-picker').open)return;
      const next={};let count=0;for(const [type,result] of pages){if(!result||!Array.isArray(result.items)||result.items.length>25)throw new Error('invalid');
      for(const item of result.items){if(!item||typeof item.title!=='string'||typeof item.code!=='string'||!/^[0-9a-f-]{36}$/i.test(item.id))throw new Error('invalid');count++;const button=document.createElement('button');button.type='button';button.className='devflow-result';button.textContent=item.code+'  '+item.title;button.title=item.title;button.addEventListener('click',()=>{
        const selected=selectedDevFlowProject(),current=JSON.stringify([selected.tenant,selected.project,$('devflow-query').value.trim(),$('devflow-kind').value]);
        if(pickerQuery!==identity||current!==identity||!$('devflow-picker').open||state.conversation!==conversation||state.user!==user||state.accessSuspended||state.accessCheck||composer.busy()||composer.pending())return;
        const link=devflowReference(pickerOrigin,type==='work-items'?'work-item':type==='test-cases'?'test-case':'requirement',tenant,project,item.id);const input=$('message-input'),value=input.value+(input.value?'\n':'')+link;
        if(value.length>1000){$('devflow-search-status').textContent='消息内容超过长度限制，请先精简。';return;}input.value=value;input.dispatchEvent(new Event('input',{bubbles:true}));closeDevFlowPicker();input.focus();
      });
      if(type==='requirements' && requirementLinksAvailable && $('devflow-kind').dataset.requirementWrite==='true' && state.selected.size){
        const row=document.createElement('div'),associate=document.createElement('button'),selectedIds=[...state.selected];row.className='devflow-result-row';associate.type='button';associate.className='secondary devflow-associate';associate.textContent='关联所选消息';associate.setAttribute('aria-label','将所选消息关联至 '+item.code+' '+item.title);
        associate.addEventListener('click',async()=>{
          const selected=selectedDevFlowProject(),current=JSON.stringify([selected.tenant,selected.project,$('devflow-query').value.trim(),$('devflow-kind').value]);
          if(requirementLinkBusy||pickerQuery!==identity||current!==identity||!$('devflow-picker').open||state.conversation!==conversation||state.user!==user||$('devflow-key').value!==key||state.accessSuspended||state.accessCheck||JSON.stringify([...state.selected])!==JSON.stringify(selectedIds))return;
          requirementLinkBusy=true;associate.disabled=true;$('devflow-search-status').textContent='正在关联…';
          try{await api('/api/devflow/open/requirements/discussion-source/link',{method:'POST',headers:{'X-DevFlow-Api-Key':key},body:JSON.stringify({tenant,project,requirementId:item.id,conversationId:conversation,messageIds:selectedIds})});
            if(state.user===user&&state.conversation===conversation&&$('devflow-picker').open&&pickerQuery===identity){associate.textContent='已关联';$('devflow-search-status').textContent='所选消息已关联至 '+item.code+'。';}
          }catch(error){if(state.user===user&&state.conversation===conversation&&$('devflow-picker').open&&pickerQuery===identity){$('devflow-search-status').textContent=error.status===409?'该需求已有其他关联消息。':error.status===424?'密钥无效或没有需求编辑权限。':error.status===404?'所选消息已不可访问。':'关联结果未确认，可重新点击重试。';if(error.login)failure(error);}}
          finally{requirementLinkBusy=false;if(associate.isConnected)associate.disabled=false;}
        });row.append(button,associate);$('devflow-results').append(row);
      }else $('devflow-results').append(button);}
      if(result.nextCursor)next[type]=result.nextCursor;}
      pickerCursor=Object.keys(next).length?next:null;show($('devflow-more'),!!pickerCursor);$('devflow-search-status').textContent=count?(requirementLinksAvailable&&state.selected.size?'选择事项插入链接，或将所选消息关联至需求。':'选择一项，将链接加入消息。'):pickerCursor?'本页无结果，可继续加载。':'没有找到匹配事项。';
    }catch(error){if(generation!==pickerGeneration)return;clearPickerResults();$('devflow-search-status').textContent=error.status===424?'密钥无效、已过期或没有项目权限。':'搜索暂不可用，请检查连接后重试。';if(error.login)failure(error);}
  }
  $('devflow-search-form').addEventListener('submit',event=>{event.preventDefault();void searchDevFlow();});$('devflow-more').addEventListener('click',()=>{void searchDevFlow(true);});
  const realtime=createRealtimeBridge({
    capability:async()=>((await api('/api/im/capability'))?.available===true),
    load:()=>import('/assets/easemob-refresh.js'),
    credential:()=>api('/api/im/credentials',{method:'POST',body:'{}'}),
    onRefresh:()=>synchronize(true),onAuthFailure:failure
  });
  const conversationList=createConversationList({
    load:after=>api('/api/conversations/recent?limit=50'+(after===null?'':'&'+new URLSearchParams({afterTime:after.activityAt,afterId:after.conversationId}))),
    idOf:item=>{if(!item||typeof item.activityAt!=='string'||!Number.isFinite(Date.parse(item.activityAt)))throw new Error('Invalid activity');return item.conversationId;},cursorOf:item=>item,
    onChange:view=>drawConversations(view.items,view.hasMore),onError:failure
  });
  const projectPicker = createProjectPicker({ select: $('draft-project'), status: $('draft-project-status'), more: $('more-projects'),
    createElement: tag => document.createElement(tag), load: cursor => api('/api/discussion-projects' + (cursor === null ? '' : '?after=' + encodeURIComponent(cursor))), onLogin: failure });
  const handoff = createDraftHandoff({makeId:()=>crypto.randomUUID(),send:body=>api('/api/discussion-draft-handoffs',{method:'POST',body:JSON.stringify(body)}),onChange:renderHandoff,onPending:rememberHandoff,
    recover:locator=>api('/api/discussion-draft-handoffs/'+encodeURIComponent(locator.draftId)+'?'+new URLSearchParams({projectId:locator.projectId}))});
  let openApiOrigin=null,openApiPending=null,openApiSelection=[],openApiPhase='idle',recoveredDraft=false;
  async function loadOpenApiHandoff(){
    const generation=state.draftGeneration,user=state.user;openApiOrigin=null;show($('open-api-handoff'),false);show($('open-api-handoff-link'),false);show($('handoff-button'),false);show($('retry-open-api-capability'),false);$('draft-project').hidden=true;document.querySelector('label[for="draft-project"]').hidden=true;$('draft-project-status').textContent='';show($('more-projects'),false);$('handoff-status').textContent='正在检查交接功能…';
    try{const config=await api('/api/discussion-grants/capability');if(generation!==state.draftGeneration||user!==state.user)return null;const origin=new URL(config.productOrigin);if(origin.protocol!=='https:'||origin.username||origin.password||origin.pathname!=='/'||origin.search||origin.hash)throw new Error('invalid');openApiOrigin=origin.origin;show($('open-api-handoff'),true);show($('handoff-button'),false);$('draft-project').disabled=true;$('draft-project').hidden=true;document.querySelector('label[for="draft-project"]').hidden=true;$('draft-project-status').textContent='在 DevFlow 中选择目标项目。';$('handoff-status').textContent='';show($('more-projects'),false);return true;}catch(error){if(generation!==state.draftGeneration||user!==state.user)return null;if(error.login){failure(error);return null;}if(error.status===404){$('handoff-status').textContent='';return false;}$('handoff-status').textContent='交接暂时不可用，草稿已保留，请重试。';show($('retry-open-api-capability'),true);return null;}
  }
  function showLegacyHandoff(){ $('draft-project').hidden=false;document.querySelector('label[for="draft-project"]').hidden=false;show($('handoff-button'),true);void projectPicker.start(); }
  $('retry-open-api-capability').addEventListener('click',()=>{void (async()=>{if(!state.user||!state.conversation||state.accessSuspended||!(openApiPhase==='idle'||openApiPhase==='uncertain'&&openApiPending)||!openApiSelection.length)return;const generation=state.draftGeneration,conversation=state.conversation,button=$('retry-open-api-capability');button.disabled=true;try{const available=await loadOpenApiHandoff();if(generation!==state.draftGeneration||conversation!==state.conversation)return;if(available===true&&openApiPending){$('open-api-handoff').textContent='重试交接';$('handoff-status').textContent='交接结果未确认，可原样重试。';}else if(available===false){if(recoveredDraft||openApiPending){$('handoff-status').textContent='交接功能暂不可用，请稍后重试。';show($('retry-open-api-capability'),true);}else{showLegacyHandoff();}}}finally{if(generation===state.draftGeneration)button.disabled=false;}})();});
  $('open-api-handoff').addEventListener('click',async()=>{
    if(!openApiOrigin||!state.conversation||!openApiSelection.length)return;
    if(!openApiPending){const pending={conversation:state.conversation,id:crypto.randomUUID(),secret:'grant1-'+crypto.randomUUID(),messageIds:[...openApiSelection],text:$('draft-text').value};if(recoveredDraft?!prepareWorkSubmission():!preparePendingGrant(pending))return;openApiPending=pending;}
    const pending=openApiPending;const button=$('open-api-handoff');openApiPhase='sending';show($('open-api-create-requirement'),false);button.disabled=true;$('draft-text').disabled=true;$('handoff-status').textContent='正在交接…';
    try{await api('/api/conversations/'+encodeURIComponent(pending.conversation)+'/discussion-grants',{method:'POST',body:JSON.stringify({id:pending.id,secret:pending.secret,messageIds:pending.messageIds,text:pending.text})});if(openApiPending!==pending)return;if(!prepareWorkSubmission()){openApiPhase='uncertain';button.disabled=false;button.textContent='重试交接';return;}openApiPhase='ready';const params=new URLSearchParams({id:pending.id,secret:pending.secret});if(recoveredDraft)params.set('mode','link');$('open-api-handoff-link').href=openApiOrigin+'/#/msgflow-import?'+params;show($('open-api-handoff-link'),true);show($('open-api-create'),!!pickerOrigin&&!recoveredDraft);show(button,false);$('handoff-status').textContent='选择项目并确认创建。';}
    catch(error){if(openApiPending!==pending)return;openApiPhase='uncertain';button.disabled=false;button.textContent='重试交接';$('handoff-status').textContent=error.status===409?'交接已过期或请求冲突，请关闭草稿后重新整理。':'交接结果未确认，可原样重试。';if(error.login)failure(error);else if(error.status===403||error.status===404){pending.recheckSource=true;const generation=state.generation;handleConversationFailure({},pending.conversation,generation);void revalidateConversation();}}
  });
  $('open-api-create').addEventListener('click',()=>{if(recoveredDraft||!openApiPending||openApiPhase!=='ready'||!pickerOrigin||!closeDevFlowPicker())return;pickerMode='create';$('devflow-picker-title').textContent='创建工作项';show($('devflow-search-controls'),false);show($('devflow-create-controls'),true);$('devflow-create-title').value='';$('devflow-create-type').value='TASK';$('devflow-picker').showModal();$('devflow-key').focus();});
  $('open-api-create-requirement').addEventListener('click',()=>{
    if(recoveredDraft||openApiPhase!=='idle'||!state.conversation||!openApiSelection.length||!pickerOrigin||!requirementLinksAvailable||!closeDevFlowPicker())return;
    directRequirementSource={conversation:state.conversation,messageIds:[...openApiSelection],text:$('draft-text').value};pickerMode='requirement-create';$('devflow-picker-title').textContent='创建需求';show($('devflow-search-controls'),false);show($('devflow-create-controls'),true);$('devflow-create-title').value='';
    for(const option of $('devflow-create-type').options)option.disabled=option.value!=='REQUIREMENT';$('devflow-create-type').value='REQUIREMENT';$('devflow-picker').showModal();$('devflow-key').focus();
  });
  let messageRecoveryGeneration=0,recoveredMessage=null;
  const messageRecovery=createDurableMessageRecovery({persistent:browserStorage('localStorage'),session:browserStorage('sessionStorage'),current:()=>state.user,
    read:item=>api('/api/conversations/'+encodeURIComponent(item.conversation)+'/messages/'+encodeURIComponent(item.messageId))});
  const composer=createMessageComposer({makeId:()=>currentDraftId||crypto.randomUUID(),send:(request,signal)=>api('/api/conversations/'+encodeURIComponent(request.conversation)+(request.recipients?.length?'/mentioned-messages':request.replyTo?'/message-replies':'/messages'),{method:'POST',signal,body:JSON.stringify({messageId:request.messageId,content:request.content,...(request.replyTo?{replyTo:request.replyTo}:{}),...(request.recipients?.length?{recipients:request.recipients}:{})})}),
    onPending:item=>{if(!messageRecovery.record(item))notice('无法保存发送结果核对入口，请保留此页面。');else if(messageRecovery.lastMode()==='session')notice('发送结果核对入口只能保留在当前标签页，请勿关闭。');renderMessageRecovery();},
    onSent:item=>{const record=messageRecovery.list().find(x=>x.conversation===item.conversation&&x.messageId===item.messageId);if(record)messageRecovery.forget(record);messageRecoveryGeneration++;renderMessageRecovery();}});
  const contacts=createContactSearch({
    load:(keyword,after)=>{const q=new URLSearchParams({keyword});if(after!==null)q.set('after',after);return api('/api/contacts?'+q);},
    open:target=>api('/api/direct-conversations',{method:'POST',body:JSON.stringify({targetSubjectId:target})}),
    onChange:renderContacts,onLogin:failure,
    onOpened:id=>{void (async()=>{if(await openConversation(id)){show($('contacts'),false);contacts.reset();void loadConversations();}})();}
  });
  function renderContacts(view) {
    const busy=['loading','opening'].includes(view.phase);$('contact-search-submit').disabled=busy;$('contact-more').disabled=busy;
    $('close-contacts').disabled=view.phase==='opening';show($('contact-more'),view.hasMore&&view.phase==='ready');
    $('contact-results').replaceChildren();
    for(const person of view.items){const button=document.createElement('button'),name=document.createElement('strong'),meta=document.createElement('span');
      button.type='button';button.className='person-button';button.disabled=busy;name.textContent=person.displayName;name.title=person.displayName;
      meta.textContent=[person.organization,person.subjectId].filter(Boolean).join(' · ');meta.title=meta.textContent;button.append(name,meta);
      button.addEventListener('click',()=>{void contacts.open(person.subjectId);});$('contact-results').append(button);}
    $('contact-status').textContent=view.phase==='loading'?'正在查找…':view.phase==='opening'?'正在打开会话…':view.phase==='error'?'无法查找或打开会话，请检查权限后重试。':view.phase==='ready'&&!view.items.length?'没有找到匹配的同事。':view.phase==='idle'?'输入姓名、组织或员工编号查找。':'';
  }
  let directoryCapabilityGeneration=0,groupCapabilityGeneration=0,directoryCapabilityKnown=false,groupCapabilityKnown=false,directoryCapabilityPending=false,groupCapabilityPending=false;
  async function loadDirectoryCapabilities() {
    const user=state.user;if(!user||directoryCapabilityPending)return;
    const sequence=++directoryCapabilityGeneration;directoryCapabilityPending=true;let contactsKnown=false,adminKnown=false;
    try{
      try{const result=await api('/api/contacts/capability');if(user!==state.user||sequence!==directoryCapabilityGeneration)return;if(typeof result?.available!=='boolean')throw new Error('invalid capability');contactsKnown=true;state.directoryAvailable=result.available;show($('open-contacts'),state.directoryAvailable);if(state.directoryAvailable)for(const button of $('conversations').querySelectorAll('button'))void annotateConversation(button.dataset.conversationId,button);}
      catch(error){if(user!==state.user||sequence!==directoryCapabilityGeneration)return;contactsKnown=error.status===404;state.directoryAvailable=false;show($('open-contacts'),false);if(error.login){failure(error);return;}}
      try{const result=await api('/api/directory/capability');if(user!==state.user||sequence!==directoryCapabilityGeneration)return;if(typeof result?.manage!=='boolean')throw new Error('invalid capability');adminKnown=true;show($('open-directory-admin'),result.manage);}
      catch(error){if(user!==state.user||sequence!==directoryCapabilityGeneration)return;adminKnown=error.status===404;show($('open-directory-admin'),false);if(error.login){failure(error);return;}}
      directoryCapabilityKnown=contactsKnown&&adminKnown;
    }finally{if(sequence===directoryCapabilityGeneration)directoryCapabilityPending=false;}
  }
  $('open-contacts').addEventListener('click',()=>{if(!closeDirectory()||!closeAccount()||!closeGroup())return;closeMessageSearch();closeGroupMembers();show($('contacts'),true);$('contact-keyword').focus();});
  $('close-contacts').addEventListener('click',()=>{contacts.reset();show($('contacts'),false);$('open-contacts').focus();});
  $('contact-search-form').addEventListener('submit',event=>{event.preventDefault();const keyword=$('contact-keyword').value.trim();if(!keyword){$('contact-status').textContent='请输入姓名、组织或员工编号。';return;}void contacts.start(keyword);});
  $('contact-more').addEventListener('click',()=>{void contacts.next();});
  const directoryState={generation:0,items:[],cursor:null,query:'',busy:false,edit:null,pending:null,role:null,visited:new Set()};
  function employeeValues(){return {subjectId:$('employee-id').value.trim(),displayName:$('employee-name').value.trim(),organization:$('employee-org').value.trim(),enabled:$('employee-enabled').checked,version:directoryState.edit?.version??0};}
  function employeeDirty(){if(!directoryState.edit)return false;const values=employeeValues();return Object.keys(values).some(key=>values[key]!==directoryState.edit[key]);}
  function discardEmployee(){return !directoryState.edit||(!directoryState.pending&&!employeeDirty())||window.confirm(directoryState.pending?'保存结果尚未确认，关闭后需要重新核对。是否继续？':'员工资料已有修改，是否放弃？');}
  function clearEmployee(){directoryState.edit=null;directoryState.pending=null;directoryState.role=null;show($('employee-form'),false);show($('employee-role'),false);$('employee-status').textContent='';$('employee-id').value='';$('employee-name').value='';$('employee-org').value='';$('employee-enabled').checked=false;renderDirectory();}
  function closeDirectory(force=false){if(!force&&(directoryState.busy||!discardEmployee()))return false;directoryState.generation++;directoryState.busy=false;directoryState.items=[];directoryState.cursor=null;clearEmployee();$('directory-results').replaceChildren();show($('directory-admin'),false);return true;}
  function validEmployee(item){return item&&typeof item.subjectId==='string'&&item.subjectId.length>0&&item.subjectId.length<=255&&typeof item.displayName==='string'&&item.displayName.length>0&&item.displayName.length<=255&&typeof item.organization==='string'&&item.organization.length<=255&&typeof item.enabled==='boolean'&&Number.isSafeInteger(item.version)&&item.version>0;}
  function renderDirectory(){
    $('directory-results').replaceChildren();
    for(const person of directoryState.items){const button=document.createElement('button'),name=document.createElement('strong'),meta=document.createElement('span');
      button.type='button';button.className='person-button';button.disabled=directoryState.busy;name.textContent=person.displayName;name.title=person.displayName;
      meta.textContent=[person.organization,person.subjectId,person.enabled?'启用':'停用'].filter(Boolean).join(' · ');meta.title=meta.textContent;button.append(name,meta);
      button.addEventListener('click',()=>{if(discardEmployee())void editEmployee(person);});$('directory-results').append(button);}
    show($('directory-more'),directoryState.cursor!==null);$('directory-more').disabled=directoryState.busy;show($('directory-new'),!directoryState.edit);$('directory-new').disabled=directoryState.busy;
    const locked=directoryState.busy||!!directoryState.pending;$('employee-id').disabled=locked||(directoryState.edit?.version??0)>0;
    $('employee-name').disabled=locked;$('employee-org').disabled=locked;$('employee-enabled').disabled=locked;$('employee-cancel').disabled=directoryState.busy;
  }
  async function loadDirectory(append=false){
    if(directoryState.busy)return;const generation=++directoryState.generation,requested=append?directoryState.cursor:null;if(!append)directoryState.visited=new Set();
    directoryState.busy=true;$('directory-status').textContent='正在加载员工…';renderDirectory();
    try{const params=new URLSearchParams({keyword:directoryState.query});if(requested!==null)params.set('after',requested);
      const page=await api('/api/directory/employees?'+params);if(generation!==directoryState.generation)return;
      if(!page||!Array.isArray(page.items)||page.items.length>20||page.items.some(item=>!validEmployee(item))||!(page.nextCursor===null||typeof page.nextCursor==='string'&&page.nextCursor.length>0&&page.nextCursor.length<=255&&!/[\u0000-\u001f\u007f]/.test(page.nextCursor))||page.nextCursor!==null&&(page.nextCursor===requested||directoryState.visited.has(page.nextCursor)))throw new Error('invalid page');
      const combined=append?[...directoryState.items,...page.items]:page.items;if(new Set(combined.map(item=>item.subjectId)).size!==combined.length)throw new Error('invalid page');
      if(requested!==null)directoryState.visited.add(requested);directoryState.items=combined;directoryState.cursor=page.nextCursor;$('directory-status').textContent=combined.length?'':'暂无匹配员工。';
    }catch(error){if(generation!==directoryState.generation)return;directoryState.items=[];directoryState.cursor=null;$('directory-status').textContent='员工目录暂不可用，请检查权限后重试。';if(error.login)failure(error);}
    finally{if(generation===directoryState.generation){directoryState.busy=false;renderDirectory();renderRole();}}
  }
  function fillEmployee(item){directoryState.edit={...item};directoryState.pending=null;directoryState.role=null;
    $('employee-id').value=item.subjectId;$('employee-id').disabled=item.version>0;$('employee-name').value=item.displayName;$('employee-org').value=item.organization;$('employee-enabled').checked=item.enabled;
    $('employee-form-title').textContent=item.version?'编辑员工':'新增员工';$('employee-save').textContent='保存员工';$('employee-save').disabled=false;$('employee-status').textContent='';show($('employee-role'),false);show($('employee-form'),true);renderDirectory();}
  async function editEmployee(item){fillEmployee(item);const current=directoryState.edit;
    try{const role=await api('/api/directory/administrators?'+new URLSearchParams({subjectId:item.subjectId}));if(directoryState.edit!==current)return;
      if(!role||typeof role.assigned!=='boolean'||typeof role.bootstrap!=='boolean')throw new Error('invalid role');directoryState.role=role;renderRole();
    }catch(error){if(directoryState.edit!==current)return;$('employee-status').textContent='目录角色暂不可用。';if(error.login)failure(error);}}
  function renderRole(){const role=directoryState.role,item=directoryState.edit;if(!role||!item)return;show($('employee-role'),true);
    $('employee-role-label').textContent=role.bootstrap?'此员工是配置的初始管理员。':role.assigned?'已授权目录管理。':'未授权目录管理。';
    $('employee-role-toggle').textContent=role.assigned?'取消目录管理权限':'授予目录管理权限';$('employee-role-toggle').disabled=directoryState.busy||role.bootstrap||!item.enabled;}
  async function saveDirectoryEmployee(event){
    event.preventDefault();if(!directoryState.edit||directoryState.busy)return;
    const payload=directoryState.pending||employeeValues();if(!payload.subjectId||!payload.displayName){$('employee-status').textContent='请填写员工编号和姓名。';return;}
    if(!payload.enabled&&directoryState.edit.enabled&&!window.confirm('停用后，该员工将无法继续访问消息和管理员工。确认停用？'))return;
    const current=directoryState.edit;directoryState.busy=true;directoryState.pending=payload;$('employee-save').disabled=true;$('employee-status').textContent='正在保存…';renderDirectory();
    try{const result=await saveEmployee(payload,value=>api('/api/directory/employees',{method:'PUT',body:JSON.stringify(value)}),id=>api('/api/directory/employee?'+new URLSearchParams({subjectId:id})));
      if(directoryState.edit!==current)return;
      if(result.kind==='saved'){fillEmployee(result.employee);$('employee-status').textContent='员工资料已保存。';directoryState.busy=false;void loadDirectory();void editEmployeeRole(result.employee);if(result.employee.subjectId===state.user?.subjectId){void loadDirectoryCapabilities();void loadGroupCapability();}}
      else if(result.kind==='conflict'){directoryState.pending=null;$('employee-status').textContent='资料已变化，请重新选择员工核对。';$('employee-save').disabled=true;}
      else if(result.kind==='denied'){directoryState.pending=null;$('employee-status').textContent='无法保存，请检查输入和管理权限。';}
      else {$('employee-status').textContent='保存结果尚未确认，请原样重试。';$('employee-save').textContent='重试保存';}
    }catch(error){if(error.login)failure(error);else $('employee-status').textContent='保存暂不可用，请稍后重试。';}
    finally{if(directoryState.edit===current){directoryState.busy=false;if($('employee-status').textContent!=='资料已变化，请重新选择员工核对。')$('employee-save').disabled=false;renderDirectory();}}
  }
  async function editEmployeeRole(item){const current=directoryState.edit;if(!current||current.subjectId!==item.subjectId)return;
    try{const role=await api('/api/directory/administrators?'+new URLSearchParams({subjectId:item.subjectId}));if(directoryState.edit!==current)return;if(!role||typeof role.assigned!=='boolean'||typeof role.bootstrap!=='boolean')throw new Error('invalid role');directoryState.role=role;renderRole();}
    catch(error){if(error.login)failure(error);}}
  async function toggleDirectoryRole(){const item=directoryState.edit,role=directoryState.role;if(!item||!role||role.bootstrap||directoryState.busy)return;
    const intended=!role.assigned;directoryState.busy=true;renderRole();$('employee-status').textContent='正在更新目录管理权限…';
    try{await api('/api/directory/administrators',{method:'PUT',body:JSON.stringify({subjectId:item.subjectId,enabled:intended})});
      const updated=await api('/api/directory/administrators?'+new URLSearchParams({subjectId:item.subjectId}));if(directoryState.edit!==item)return;
      if(!updated||updated.assigned!==intended||typeof updated.bootstrap!=='boolean')throw new Error('invalid role');directoryState.role=updated;$('employee-status').textContent='目录管理权限已更新。';
    }catch(error){if(directoryState.edit!==item)return;if(error.login)failure(error);else $('employee-status').textContent='权限变更未确认，请重新选择员工核对。';}
    finally{if(directoryState.edit===item){directoryState.busy=false;renderRole();}}
  }
  $('open-directory-admin').addEventListener('click',()=>{if(!closeAccount()||!closeGroup())return;closeMessageSearch();closeGroupMembers();contacts.reset();show($('contacts'),false);show($('directory-admin'),true);directoryState.query='';$('directory-keyword').value='';void loadDirectory();});
  $('close-directory-admin').addEventListener('click',()=>{if(closeDirectory())$('open-directory-admin').focus();});
  $('directory-search-form').addEventListener('submit',event=>{event.preventDefault();if(!discardEmployee())return;clearEmployee();directoryState.query=$('directory-keyword').value.trim();void loadDirectory();});
  $('directory-more').addEventListener('click',()=>{if(directoryState.cursor!==null)void loadDirectory(true);});
  $('directory-new').addEventListener('click',()=>{if(!discardEmployee())return;fillEmployee({subjectId:'',displayName:'',organization:'',enabled:true,version:0});$('employee-id').focus();});
  $('employee-cancel').addEventListener('click',()=>{if(!directoryState.busy&&discardEmployee())clearEmployee();});
  $('employee-form').addEventListener('submit',event=>{void saveDirectoryEmployee(event);});$('employee-role-toggle').addEventListener('click',()=>{void toggleDirectoryRole();});
  const groupDraft=createGroupDraft({makeId:()=>crypto.randomUUID(),send:input=>api('/api/group-conversations',{method:'POST',body:JSON.stringify(input)})});
  let groupSearchView=null,groupGeneration=0;
  const groupSearch=createContactSearch({load:(keyword,after)=>{const q=new URLSearchParams({keyword});if(after!==null)q.set('after',after);return api('/api/contacts?'+q);},open:async()=>{},onOpened:()=>{},onLogin:failure,onChange:renderGroupSearch});
  function renderGroupSearch(view){groupSearchView=view;const locked=groupDraft.state().pending||groupDraft.state().busy;$('group-search-results').replaceChildren();
    for(const person of view.items){const button=document.createElement('button'),name=document.createElement('strong'),meta=document.createElement('span');button.type='button';button.className='person-button';name.textContent=person.displayName;name.title=person.displayName;meta.textContent=[person.organization,person.subjectId].filter(Boolean).join(' · ');meta.title=meta.textContent;button.append(name,meta);button.disabled=locked||groupDraft.state().people.some(p=>p.subjectId===person.subjectId);button.addEventListener('click',()=>{try{groupDraft.add(person);drawGroup();}catch(_){$('group-status').textContent='无法添加该成员。';}});$('group-search-results').append(button);}
    $('group-search-status').textContent=view.phase==='loading'?'正在查找…':view.phase==='error'?'无法查找同事，请稍后重试。':view.phase==='ready'&&!view.items.length?'没有找到匹配的同事。':'';show($('group-search-more'),view.hasMore&&view.phase==='ready');$('group-search-more').disabled=locked||view.phase==='loading';}
  function drawGroup(){const value=groupDraft.state(),locked=value.pending||value.busy;$('group-members').replaceChildren();$('group-members-label').textContent=`已选同事（${value.people.length}，至少选择 2 人）`;
    for(const person of value.people){const button=document.createElement('button');button.type='button';button.className='secondary';button.textContent=person.displayName+' ×';button.title='移除 '+person.displayName;button.disabled=locked;button.addEventListener('click',()=>{groupDraft.remove(person.subjectId);drawGroup();});$('group-members').append(button);}
    $('group-name').disabled=locked;$('group-keyword').disabled=locked;$('group-search').querySelector('button').disabled=locked;$('group-submit').disabled=value.busy||(!value.pending&&value.people.length<2);$('group-submit').textContent=value.busy?'正在创建…':value.pending?'重试创建':'创建群聊';$('close-group').disabled=value.busy;if(groupSearchView)renderGroupSearch(groupSearchView);}
  function closeGroup(force=false){const value=groupDraft.state();if(!force&&(value.busy||value.pending&&!window.confirm('群可能已经创建。离开后请先检查会话列表，避免重复创建。是否离开？')))return false;groupDraft.reset(force);groupGeneration++;groupSearch.reset();$('group-search').reset();$('group-form').reset();$('group-status').textContent='';show($('group-panel'),false);drawGroup();return true;}
  async function loadGroupCapability(){
    const user=state.user;if(!user||groupCapabilityPending)return;
    const sequence=++groupCapabilityGeneration;groupCapabilityPending=true;
    try{const [result,contacts]=await Promise.all([api('/api/group-conversations/capability'),api('/api/contacts/capability')]);if(user!==state.user||sequence!==groupCapabilityGeneration)return;if(typeof result?.available!=='boolean'||typeof contacts?.available!=='boolean')throw new Error('invalid capability');groupCapabilityKnown=true;show($('open-group'),result.available&&contacts.available);}
    catch(error){if(user!==state.user||sequence!==groupCapabilityGeneration)return;groupCapabilityKnown=error.status===404;show($('open-group'),false);if(error.login)failure(error);}
    finally{if(sequence===groupCapabilityGeneration)groupCapabilityPending=false;}
  }
  $('open-group').addEventListener('click',()=>{if(!closeDirectory()||!closeAccount())return;closeMessageSearch();closeGroupMembers();contacts.reset();show($('contacts'),false);show($('group-panel'),true);$('group-keyword').focus();drawGroup();});
  $('close-group').addEventListener('click',()=>{if(closeGroup())$('open-group').focus();});
  $('group-search').addEventListener('submit',event=>{event.preventDefault();const keyword=$('group-keyword').value.trim();if(keyword)void groupSearch.start(keyword);});
  $('group-search-more').addEventListener('click',()=>{void groupSearch.next();});
  $('group-form').addEventListener('submit',event=>{event.preventDefault();const generation=groupGeneration,name=$('group-name').value.trim();$('group-status').textContent='正在创建…';const request=groupDraft.submit(name);drawGroup();void (async()=>{try{const result=await request;if(generation!==groupGeneration)return;if(result.kind==='created'){closeGroup(true);await loadConversations();await openConversation(result.conversationId);}else if(result.kind==='login')failure(result.error);else $('group-status').textContent=result.kind==='uncertain'?'创建结果未确认，请原样重试。':'无法创建，请核对成员与权限后重试。';}catch(_){if(generation===groupGeneration)$('group-status').textContent='请填写群名称并至少选择 2 人。';}finally{if(generation===groupGeneration)drawGroup();}})();});
  const memberPanel={generation:0,conversation:null,owner:false,busy:false,refreshSeq:0,refreshing:false,snapshot:null,searchSeq:0};
  function closeGroupMembers(){memberPanel.generation++;memberPanel.refreshSeq++;memberPanel.refreshing=false;memberPanel.snapshot=null;memberPanel.searchSeq++;memberPanel.conversation=null;memberPanel.owner=false;memberPanel.busy=false;$('leave-group').disabled=false;show($('leave-group'),false);$('group-member-list').replaceChildren();$('group-member-results').replaceChildren();$('group-member-status').textContent='';$('group-member-search-status').textContent='';$('group-member-search').reset();show($('group-member-search'),false);show($('group-member-panel'),false);}
  function memberCurrent(g,id){return memberPanel.generation===g&&memberPanel.conversation===id&&state.conversation===id&&!!state.user;}
  async function refreshGroupMembers(){
    const id=memberPanel.conversation,g=memberPanel.generation,seq=++memberPanel.refreshSeq;if(!id)return;memberPanel.refreshing=true;
    try{
      const members=await api('/api/group-conversations/'+encodeURIComponent(id)+'/members');if(!memberCurrent(g,id)||seq!==memberPanel.refreshSeq)return;
      if(!Array.isArray(members)||members.some(m=>!m||typeof m.subjectId!=='string'||typeof m.displayName!=='string'||typeof m.owner!=='boolean'))throw new Error('invalid members');
      const self=members.find(m=>m.subjectId===state.user.subjectId);if(!self)throw new Error('missing member');
      const wasOwner=memberPanel.owner;memberPanel.owner=self.owner;show($('leave-group'),!memberPanel.owner);show($('group-member-search'),memberPanel.owner);
      if(wasOwner&&!memberPanel.owner){memberPanel.searchSeq++;$('group-member-results').replaceChildren();$('group-member-search-status').textContent='';}
      const snapshot=JSON.stringify(members),list=$('group-member-list');
      if(snapshot!==memberPanel.snapshot){
        const focus=list.contains(document.activeElement)?document.activeElement:null,focusMember=focus?.dataset.member,focusTransfer=focus?.dataset.transfer;
        list.replaceChildren();
        for(const member of members){
          const row=document.createElement('div'),name=document.createElement('span');row.className='group-member-row'+(memberPanel.owner&&!member.owner?' manageable':'');name.textContent=member.displayName+(member.owner?' · 群主':'');name.title=member.displayName+' · '+member.subjectId;row.append(name);
          if(memberPanel.owner&&!member.owner){
            const button=document.createElement('button');button.type='button';button.className='secondary';button.dataset.member=member.subjectId;button.textContent='移除';button.setAttribute('aria-label','移除 '+member.displayName);button.addEventListener('click',()=>{if(window.confirm('确定将 '+member.displayName+' 移出群聊？'))void changeGroupMember('remove',member.subjectId);});
            const transfer=document.createElement('button');transfer.type='button';transfer.className='secondary';transfer.dataset.transfer=member.subjectId;transfer.textContent='移交群主';transfer.setAttribute('aria-label','将群主移交给 '+member.displayName);transfer.addEventListener('click',()=>{if(!memberPanel.busy&&window.confirm('确定将群主移交给 '+member.displayName+'？'))void transferGroupOwner(member.subjectId);});row.append(button,transfer);
          }list.append(row);
        }
        memberPanel.snapshot=snapshot;
        if(focus){const target=[...list.querySelectorAll('button')].find(b=>focusMember?b.dataset.member===focusMember:focusTransfer?b.dataset.transfer===focusTransfer:false);(target||$('manage-group')).focus({preventScroll:true});}
      }
      $('group-member-status').textContent='共 '+members.length+' 人';
    }catch(error){
      if(!memberCurrent(g,id)||seq!==memberPanel.refreshSeq)return;memberPanel.owner=false;memberPanel.snapshot=null;memberPanel.searchSeq++;$('group-member-list').replaceChildren();$('group-member-results').replaceChildren();$('group-member-search-status').textContent='';show($('leave-group'),false);show($('group-member-search'),false);if(error.login)failure(error);else $('group-member-status').textContent='无法查看群成员，请检查会话权限。';
    }finally{if(memberCurrent(g,id)&&seq===memberPanel.refreshSeq)memberPanel.refreshing=false;}
  }
  async function changeGroupMember(action,subject){const id=memberPanel.conversation,g=memberPanel.generation;if(!id||!memberPanel.owner||memberPanel.busy)return;memberPanel.refreshSeq++;memberPanel.refreshing=false;memberPanel.busy=true;$('group-member-status').textContent=action==='add'?'正在添加…':'正在移除…';try{await api('/api/group-conversations/'+encodeURIComponent(id)+'/members/'+action,{method:'POST',body:JSON.stringify({subjectId:subject})});if(!memberCurrent(g,id))return;$('group-member-results').replaceChildren();$('group-member-search-status').textContent='';await refreshGroupMembers();}catch(error){if(!memberCurrent(g,id))return;if(error.login)failure(error);else $('group-member-status').textContent='操作未确认，请刷新成员列表后重试。';}finally{if(memberCurrent(g,id))memberPanel.busy=false;}}
  async function transferGroupOwner(subject){const id=memberPanel.conversation,g=memberPanel.generation;if(!id||!memberPanel.owner||memberPanel.busy||state.accessSuspended)return;memberPanel.refreshSeq++;memberPanel.refreshing=false;memberPanel.busy=true;for(const button of $('group-member-list').querySelectorAll('button'))button.disabled=true;$('group-member-status').textContent='正在移交群主…';try{await api('/api/group-conversations/'+encodeURIComponent(id)+'/owner',{method:'POST',body:JSON.stringify({subjectId:subject})});if(!memberCurrent(g,id))return;await refreshGroupMembers();if(memberCurrent(g,id))notice('群主已移交。');}catch(error){if(!memberCurrent(g,id))return;if(error.login)failure(error);else{await refreshGroupMembers();if(memberCurrent(g,id))$('group-member-status').textContent='移交结果未确认，请核对当前群主。';}}finally{if(memberCurrent(g,id)){memberPanel.busy=false;for(const button of $('group-member-list').querySelectorAll('button'))button.disabled=false;}}}
  $('manage-group').addEventListener('click',()=>{if(!$('draft').classList.contains('hidden')){notice('请先完成或关闭当前草稿。');return;}if(!state.conversation||!closeDirectory()||!closeAccount()||!closeGroup())return;closeMessageSearch();contacts.reset();show($('contacts'),false);closeGroupMembers();memberPanel.conversation=state.conversation;show($('group-member-panel'),true);void refreshGroupMembers();});
  $('close-group-members').addEventListener('click',()=>{closeGroupMembers();$('manage-group').focus();});
  $('leave-group').addEventListener('click',()=>{void (async()=>{const id=memberPanel.conversation,g=memberPanel.generation,generation=state.generation;if(!id||memberPanel.owner||memberPanel.busy||state.accessSuspended||!mayLeaveMessage()||!window.confirm('退出后将无法查看群消息，确定退出群聊？'))return;memberPanel.refreshSeq++;memberPanel.refreshing=false;memberPanel.busy=true;$('leave-group').disabled=true;$('group-member-status').textContent='正在退出…';try{await api('/api/group-conversations/'+encodeURIComponent(id)+'/leave',{method:'POST'});if(!memberCurrent(g,id))return;handleConversationFailure({status:404},id,generation);notice('已退出群聊。');}catch(error){if(!memberCurrent(g,id))return;if(error.login)failure(error);else{$('group-member-status').textContent='退出结果未确认，请检查会话状态后重试。';void revalidateConversation();}}finally{if(memberCurrent(g,id)){memberPanel.busy=false;$('leave-group').disabled=false;}}})();});
  $('group-member-search').addEventListener('submit',event=>{event.preventDefault();const id=memberPanel.conversation,g=memberPanel.generation,keyword=$('group-member-keyword').value.trim();if(!id||!keyword||!memberPanel.owner||memberPanel.busy)return;const seq=++memberPanel.searchSeq;$('group-member-results').replaceChildren();$('group-member-search-status').textContent='正在查找…';void (async()=>{try{const result=await api('/api/contacts?'+new URLSearchParams({keyword}));if(!memberCurrent(g,id)||!memberPanel.owner||seq!==memberPanel.searchSeq)return;if(!result||!Array.isArray(result.items))throw new Error('invalid');for(const person of result.items){if(!person||typeof person.subjectId!=='string'||typeof person.displayName!=='string')continue;const button=document.createElement('button');button.type='button';button.className='person-button';button.textContent=person.displayName+' · '+person.subjectId;button.title=button.textContent;button.addEventListener('click',()=>void changeGroupMember('add',person.subjectId));$('group-member-results').append(button);}$('group-member-search-status').textContent=result.items.length?(result.nextCursor?'结果较多，请输入更精确的姓名或编号。':'选择同事加入群聊。'):'没有找到匹配的同事。';}catch(error){if(!memberCurrent(g,id)||!memberPanel.owner||seq!==memberPanel.searchSeq)return;if(error.login)failure(error);else $('group-member-search-status').textContent='无法查找同事，请稍后重试。';}})();});
  const accountState={subject:null,account:null,busy:false,generation:0};
  const accountManager=createAccountManager({
    find:subject=>api('/api/accounts/by-subject?'+new URLSearchParams({subjectId:subject})),
    create:input=>api('/api/accounts',{method:'POST',body:JSON.stringify(input)}),
    changeStatus:input=>api('/api/accounts/status',{method:'PUT',body:JSON.stringify(input)}),
    changePassword:input=>api('/api/accounts/password',{method:'PUT',body:JSON.stringify(input)})
  });
  async function loadAccountCapability(){const user=state.user;try{const result=await api('/api/accounts/capability');if(user===state.user)show($('open-account-admin'),result?.manage===true);}catch(error){show($('open-account-admin'),false);if(error.login)failure(error);}}
  function closeAccount(force=false){if(accountState.busy&&!force)return false;accountState.generation++;accountState.busy=false;accountState.subject=null;accountState.account=null;$('account-lookup').reset();$('account-create').reset();$('account-password-form').reset();$('account-status').textContent='';show($('account-create'),false);show($('account-existing'),false);show($('account-admin'),false);return true;}
  function accountBusy(busy){accountState.busy=busy;for(const el of $('account-admin').querySelectorAll('input,button'))el.disabled=busy;}
  function drawAccount(account){accountState.account=account;show($('account-existing'),!!account);show($('account-create'),!account&&!!accountState.subject);if(account){$('account-summary').textContent='登录账号：'+account.loginName+' · '+(account.enabled?'已启用':'已停用');$('account-summary').title=$('account-summary').textContent;$('account-toggle').textContent=account.enabled?'停用账号':'启用账号';}}
  function accountResult(result,action){if(result.kind==='login'){failure(result.error);return;}if(result.account)drawAccount(result.account);else if(result.kind==='saved'){accountState.subject=null;drawAccount(null);}
    $('account-status').textContent=result.kind==='saved'?action+'成功。':result.kind==='conflict'?'账号已发生变化，请核对最新信息后再操作。':result.kind==='denied'?'操作未执行，请检查权限、密码规则或账号状态。':result.kind==='uncertain'?'操作结果尚未确认，请核对账号状态；密码是否生效无法从状态判断。':'服务暂时不可用，请稍后重试。';}
  $('open-account-admin').addEventListener('click',()=>{if(!closeDirectory()||!closeGroup())return;closeMessageSearch();closeGroupMembers();contacts.reset();show($('contacts'),false);show($('account-admin'),true);$('account-subject').focus();});
  $('close-account-admin').addEventListener('click',()=>{if(closeAccount())$('open-account-admin').focus();});
  $('account-subject').addEventListener('input',()=>{if(accountState.busy)return;accountState.generation++;accountState.subject=null;accountState.account=null;$('account-create').reset();$('account-password-form').reset();$('account-status').textContent='';show($('account-create'),false);show($('account-existing'),false);});
  $('account-lookup').addEventListener('submit',event=>{event.preventDefault();if(accountState.busy)return;const subject=$('account-subject').value.trim();if(!subject)return;
    const generation=++accountState.generation;accountState.subject=null;drawAccount(null);$('account-status').textContent='正在查询…';accountBusy(true);
    void (async()=>{try{const result=await accountManager.find(subject);if(generation!==accountState.generation)return;accountState.subject=subject;
      if(result.kind==='found'){drawAccount(result.account);$('account-status').textContent='';}else if(result.kind==='missing'){drawAccount(null);$('account-status').textContent='该员工尚未开通账号。';}else accountResult(result,'查询');
    }finally{if(generation===accountState.generation)accountBusy(false);}})();});
  $('account-create').addEventListener('submit',event=>{event.preventDefault();if(accountState.busy||!accountState.subject)return;const subject=accountState.subject,generation=accountState.generation;
    const input={subjectId:subject,loginName:$('account-login').value.trim(),password:$('account-password').value};if(!input.loginName)return;accountBusy(true);$('account-status').textContent='正在开通…';
    void (async()=>{try{const result=await accountManager.create(input);if(generation===accountState.generation)accountResult(result,'开通账号');}finally{input.password='';$('account-password').value='';if(generation===accountState.generation)accountBusy(false);}})();});
  $('account-toggle').addEventListener('click',()=>{const account=accountState.account;if(!account||accountState.busy)return;if(account.enabled&&!window.confirm('停用后该账号将无法登录。确认停用？'))return;
    const generation=accountState.generation;accountBusy(true);$('account-status').textContent='正在更新…';void (async()=>{try{const result=await accountManager.setEnabled(account,!account.enabled);if(generation===accountState.generation)accountResult(result,'更新账号状态');}finally{if(generation===accountState.generation)accountBusy(false);}})();});
  $('account-password-form').addEventListener('submit',event=>{event.preventDefault();const account=accountState.account;if(!account||accountState.busy)return;let password=$('account-new-password').value;const generation=accountState.generation;
    accountBusy(true);$('account-status').textContent='正在重置密码…';void (async()=>{try{const result=await accountManager.resetPassword(account,password);if(generation===accountState.generation)accountResult(result,'重置密码');}finally{password='';$('account-new-password').value='';if(generation===accountState.generation)accountBusy(false);}})();});
  function renderHandoff(current=handoff.state()) {
    const locked=['sending','uncertain','conflict','ready','completed'].includes(current.phase);
    $('draft-project').disabled=locked||$('draft-project').options.length<=1; $('draft-text').disabled=locked; $('more-projects').disabled=locked;
    $('handoff-button').disabled=current.phase==='sending'||current.phase==='conflict'||current.phase==='ready'||(!locked&&!$('draft-project').value);
    $('handoff-button').textContent=current.phase==='sending'?'正在交接…':current.phase==='uncertain'?'重试交接':'交接至 DevFlow';
    show($('handoff-button'),!['ready','completed'].includes(current.phase));show($('handoff-link'),current.phase==='ready');
    show($('handoff-hint'),current.phase!=='completed');
    if(current.phase==='ready'){$('handoff-link').href=current.url;$('handoff-status').textContent='草稿已交接，请在 DevFlow 检查后确认创建。';}
    else {$('handoff-link').removeAttribute('href');$('handoff-status').textContent=current.phase==='completed'?'工作项已创建并关联原讨论。':current.phase==='uncertain'?'交接结果尚未确认，请勿刷新页面，可原样重试。':current.phase==='conflict'?'草稿内容发生冲突，请关闭后重新整理。':current.phase==='denied'?(current.status===404?'消息不可访问或交接功能尚未开启。':current.status===400?'草稿内容无效，请检查后重试。':'无法交接，请检查 DevFlow 连接及项目权限。'):'';}
    if(current.login)failure(Object.assign(new Error('登录已失效，请重新登录。'),{login:true}));
  }
  function clearDraft() { if(['create','requirement-create'].includes(pickerMode))closeDevFlowPicker(true);directRequirementSource=null;openApiPending=null;openApiOrigin=null;openApiSelection=[];openApiPhase='idle';recoveredDraft=false;show($('source-recreate-draft'),!!state.sourceLink?.recovery&&workflowAvailable);$('handoff-hint').textContent='交接后在 DevFlow 检查并确认创建工作项。';$('open-api-handoff').disabled=false;$('open-api-handoff').textContent='交接至 DevFlow';$('retry-open-api-capability').disabled=false;show($('retry-open-api-capability'),false);$('draft-project').hidden=false;document.querySelector('label[for="draft-project"]').hidden=false;$('draft-text').disabled=false;show($('draft-truncated'),false);show($('open-api-handoff'),false);show($('open-api-create'),false);show($('open-api-create-requirement'),false);show($('open-api-handoff-link'),false); state.draftGeneration++; state.draftOriginal = ''; handoff.reset(); projectPicker.reset(); $('draft-text').value = ''; show($('draft'), false); }
  function mayDiscardDraft() {
    if(directPublication.state().phase==='sending'){notice('正在发送工作项入口，请稍候。');return false;}
    if(directPublication.state().phase==='uncertain')return window.confirm('发送结果尚未确认，离开后不能在此重试。是否继续？');
    if(directRequirement.state().phase==='sending'){notice('正在创建需求，请稍候。');return false;}
    if(directRequirement.hasPending())return window.confirm('需求创建或关联结果尚未确认，离开后可从待核对需求中恢复。是否继续？');
    if(directCreate.state().phase==='sending'){notice('正在创建工作项，请稍候。');return false;}
    if(directCreate.hasPending())return window.confirm('创建或关联结果尚未确认，离开后需到 DevFlow 核对。是否继续？');
    if(openApiPhase==='sending'){notice('正在交接，请稍候。');return false;}
    if(openApiPhase==='uncertain')return window.confirm('交接结果尚未确认，离开可能影响后续核对。是否继续？');
    if(openApiPhase==='ready')return window.confirm('关闭后将丢失当前交接入口，需要重新发起交接。是否继续？');
    const phase=handoff.state().phase;
    if(phase==='sending'){notice('正在交接，请稍候。');return false;}
    if(['uncertain','conflict'].includes(phase))return window.confirm('交接结果尚未处理，离开后将无法在此页面继续重试。是否继续？');
    if(phase==='ready')return true;
    return confirmDraftDiscard(!$('draft').classList.contains('hidden'), $('draft-text').value, state.draftOriginal, message => window.confirm(message));
  }
  function clearConversationSelection(){for(const node of $('conversations').querySelectorAll('button'))node.setAttribute('aria-current','false');}
  function clearSource() { state.sourceLink = null; $('source-messages').replaceChildren(); $('linked-source-title').textContent='关联讨论'; show($('source-recreate-draft'),false);show($('linked-source'), false); }
  const conversationDrafts=new Map(),workDrafts=new Map();let restoringConversation=null,restoringReply=null,currentDraftId=null,parkedWorkDraft=null;
  function renderParkedWorkDraft(){const available=!!state.user&&!!parkedWorkDraft&&workDrafts.has(parkedWorkDraft);show($('resume-work-draft'),available);show($('search-draft-hint'),available);}
  $('resume-work-draft').addEventListener('click',()=>{void (async()=>{const id=parkedWorkDraft;if(!id||!workDrafts.has(id))return;if(state.conversation===id&&(state.selected.size||!$('draft').classList.contains('hidden'))){notice('请先取消所选消息或完成当前草稿。');return;}closeMessageSearch();if(!await openConversation(id,false,true))return;if(state.conversation!==id||state.accessSuspended)return;await restoreWorkDraft(id,state.generation,true);if(!workDrafts.has(id))parkedWorkDraft=null;renderParkedWorkDraft();})();});
  function draftStorageKey(){const u=state.user;if(!u||![u.issuer,u.tenantId,u.subjectId].every(x=>typeof x==='string'&&x.length>0&&x.length<=2048&&!/[\u0000-\u001f\u007f]/.test(x)))return null;return 'msgflow:tab-drafts:v1:'+encodeURIComponent(JSON.stringify([u.issuer,u.tenantId,u.subjectId]));}
  function validDraftId(value,max=128){return typeof value==='string'&&value.length>0&&value.length<=max&&!/[\u0000-\u001f\u007f]/.test(value);}
  function validSavedDraft(d){return d&&validDraftId(d.messageId)&&typeof d.text==='string'&&d.text.length<=1000&&(d.replyId===null||validDraftId(d.replyId))&&Array.isArray(d.mentions)&&d.mentions.length<=20&&d.mentions.every(x=>x&&validDraftId(x.subjectId,255)&&typeof x.displayName==='string'&&x.displayName.length>0&&x.displayName.length<=255&&!/[\u0000-\u001f\u007f]/.test(x.displayName));}
  function currentComposerDraft(){const text=$('message-input').value,replyId=replyTarget?.messageId||(restoringReply?.id===state.conversation?restoringReply.replyId:null);if(!currentDraftId&&(text.trim()||replyId||selectedMentions.length))currentDraftId=crypto.randomUUID();return {messageId:currentDraftId,text,replyId,mentions:selectedMentions.map(x=>({...x}))};}
  function saveTabDrafts(includeCurrent=true){const key=draftStorageKey();if(!key)return false;const drafts=new Map(conversationDrafts);if(includeCurrent&&state.conversation&&restoringConversation!==state.conversation){const d=currentComposerDraft();if(!composer.pending()&&(d.text.trim()||d.replyId||d.mentions.length))drafts.set(state.conversation,d);else drafts.delete(state.conversation);}try{const entries=[...drafts].filter(([id,d])=>validDraftId(id)&&validSavedDraft(d)).slice(0,100);if(entries.length)sessionStorage.setItem(key,JSON.stringify(entries));else sessionStorage.removeItem(key);return entries.length===drafts.size;}catch(_){return false;}}
  function loadTabDrafts(){const key=draftStorageKey();if(!key)return;try{const entries=JSON.parse(sessionStorage.getItem(key)||'[]');if(!Array.isArray(entries)||entries.length>100)return;const pending=new Set(messageRecovery.list().map(x=>JSON.stringify([x.conversation,x.messageId])));for(const entry of entries)if(Array.isArray(entry)&&entry.length===2&&validDraftId(entry[0])&&validSavedDraft(entry[1])&&!pending.has(JSON.stringify([entry[0],entry[1].messageId])))conversationDrafts.set(entry[0],entry[1]);if(pending.size)saveTabDrafts(false);}catch(_){/* 浏览器存储不可用时仍可在本页编辑 */}}
  function clearTabDrafts(){const key=draftStorageKey();if(key)try{sessionStorage.removeItem(key);sessionStorage.removeItem(key+':work');}catch(_){/* 本页仍清除内存内容 */}}

  let selectedMentions=[];
  function updateDraftMarker(id){for(const button of $('conversations').querySelectorAll('button')){if(id&&button.dataset.conversationId!==id)continue;if(conversationDrafts.has(button.dataset.conversationId)||workDrafts.has(button.dataset.conversationId))button.dataset.draft='true';else delete button.dataset.draft;labelUnread(button,Number.parseInt(button.dataset.unreadCount||'0',10));}}
  let storedWorkIds=new Set(),workStorageUnknown=false;
  function validWorkDraft(d){return d&&(d.grant===undefined||d.grant&&/^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/.test(d.grant.id)&&d.grant.secret==='grant1-'+d.grant.idSecret&&/^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/.test(d.grant.idSecret))&&Array.isArray(d.messageIds)&&d.messageIds.length>0&&d.messageIds.length<=20&&new Set(d.messageIds).size===d.messageIds.length&&d.messageIds.every(x=>validDraftId(x))&&typeof d.text==='string'&&d.text.length<=16384&&typeof d.original==='string'&&d.original.length<=16384&&typeof d.truncated==='boolean';}
  function currentWorkDraft(){return {messageIds:[...openApiSelection],text:$('draft-text').value,original:state.draftOriginal,truncated:!$('draft-truncated').classList.contains('hidden')};}
  function saveWorkDrafts(includeCurrent=true){const key=draftStorageKey();if(!key)return false;const drafts=new Map(workDrafts);if(includeCurrent&&canKeepWorkDraft())drafts.set(state.conversation,currentWorkDraft());try{const entries=[...drafts].filter(([id,d])=>validDraftId(id)&&validWorkDraft(d));if(entries.length>100||entries.length!==drafts.size)return false;if(entries.length)sessionStorage.setItem(key+':work',JSON.stringify(entries));else sessionStorage.removeItem(key+':work');storedWorkIds=new Set(entries.map(x=>x[0]));workStorageUnknown=false;return true;}catch(_){return false;}}
  function loadWorkDrafts(){const key=draftStorageKey();if(!key)return;try{const entries=JSON.parse(sessionStorage.getItem(key+':work')||'[]');if(!Array.isArray(entries)||entries.length>100){workStorageUnknown=true;return;}for(const entry of entries)if(Array.isArray(entry)&&entry.length===2&&validDraftId(entry[0])&&validWorkDraft(entry[1])){workDrafts.set(entry[0],entry[1]);storedWorkIds.add(entry[0]);}}catch(_){workStorageUnknown=true;}}
  function preparePendingGrant(pending){const id=pending.conversation,previous=workDrafts.get(id);workDrafts.set(id,{...currentWorkDraft(),grant:{id:pending.id,secret:pending.secret,idSecret:pending.secret.slice(7)}});if(saveWorkDrafts(false)){updateDraftMarker(id);return true;}if(!workStorageUnknown&&!storedWorkIds.has(id)){updateDraftMarker(id);notice('无法保存交接状态，请保留此页面。');return true;}if(previous)workDrafts.set(id,previous);else workDrafts.delete(id);$('handoff-status').textContent='无法清除已保存的草稿，请恢复浏览器存储后重试，以免重复创建。';return false;}
  function prepareWorkSubmission(){const id=state.conversation,previous=workDrafts.get(id);workDrafts.delete(id);if(saveWorkDrafts(false)||!workStorageUnknown&&!storedWorkIds.has(id)){updateDraftMarker(id);return true;}if(previous)workDrafts.set(id,previous);$('handoff-status').textContent='无法清除已保存的草稿，请恢复浏览器存储后重试，以免重复创建。';return false;}
  function canKeepWorkDraft(){return !!state.conversation&&!$('draft').classList.contains('hidden')&&!recoveredDraft&&openApiPhase==='idle'&&handoff.state().phase==='idle'&&!directCreate.hasPending()&&!directRequirement.hasPending()&&directPublication.state().phase==='idle'&&!requirementLinkBusy&&openApiSelection.length>0;}
  function keepWorkDraft(){if(!canKeepWorkDraft())return false;workDrafts.set(state.conversation,currentWorkDraft());const saved=saveWorkDrafts(false);updateDraftMarker(state.conversation);return saved;}
  async function restoreWorkDraft(id,generation,force=false){const saved=workDrafts.get(id),user=state.user,draftGeneration=state.draftGeneration,epoch=historyEpoch;if(parkedWorkDraft===id&&!force)return;if(!saved||!workflowAvailable||!user||state.accessSuspended||state.selected.size||!$('draft').classList.contains('hidden'))return;try{const messages=await loadSourceDetails(id,saved.messageIds);if(user!==state.user||generation!==state.generation||id!==state.conversation||draftGeneration!==state.draftGeneration||epoch!==historyEpoch||workDrafts.get(id)!==saved||state.accessSuspended||state.selected.size||!$('draft').classList.contains('hidden'))return;if(!Array.isArray(messages)||messages.length!==saved.messageIds.length||messages.some((item,i)=>!item||item.messageId!==saved.messageIds[i]))throw new Error('invalid source');if(!saved.grant)workDrafts.delete(id);updateDraftMarker(id);const visible=new Set(state.items.map(x=>x.messageId));state.selected=new Set(saved.messageIds.filter(id=>visible.has(id)));openApiSelection=[...saved.messageIds];if(state.selected.size<saved.messageIds.length)$('handoff-hint').textContent='已恢复 '+saved.messageIds.length+' 条原讨论整理的草稿，部分原消息不在当前列表。';state.draftOriginal=saved.original;$('draft-text').value=saved.text;if(saved.grant){openApiPending={conversation:id,id:saved.grant.id,secret:saved.grant.secret,messageIds:[...saved.messageIds],text:saved.text};openApiPhase='uncertain';$('draft-text').disabled=true;}show($('draft-truncated'),saved.truncated);show($('draft'),true);show($('open-api-create-requirement'),!saved.grant&&!!pickerOrigin&&requirementLinksAvailable);selectedLabel();drawMessages();const available=await loadOpenApiHandoff();if(generation!==state.generation||draftGeneration!==state.draftGeneration)return;if(saved.grant){if(available===true){$('open-api-handoff').textContent='重试交接';$('handoff-status').textContent='交接结果未确认，可原样重试。';}else if(available===false){$('handoff-status').textContent='交接功能暂不可用，请稍后重试。';show($('retry-open-api-capability'),true);}}else if(available===false)showLegacyHandoff();}catch(error){if(user!==state.user||generation!==state.generation||workDrafts.get(id)!==saved)return;if(error.login)failure(error);else if(error.status===404){workDrafts.delete(id);saveWorkDrafts(false);updateDraftMarker(id);notice('原讨论不可查看，未恢复工作项草稿。');}else notice('暂时无法核验工作项草稿，请稍后重新打开会话。');}}
  function stopReplyRestore(){if(!restoringReply)return;restoringReply=null;$('send').disabled=false;$('compose-status').textContent='';}
  function rememberComposer(){const id=state.conversation;if(!id||restoringConversation===id)return;if(composer.pending()){conversationDrafts.delete(id);updateDraftMarker(id);return;}const d=currentComposerDraft();if(d.text.trim()||d.replyId||d.mentions.length)conversationDrafts.set(id,d);else conversationDrafts.delete(id);updateDraftMarker(id);saveTabDrafts(false);}
  function restoreComposer(id,generation){const draft=conversationDrafts.get(id);if(!draft||state.conversation!==id||state.generation!==generation||state.accessSuspended||$('message-input').value)return;conversationDrafts.delete(id);updateDraftMarker(id);restoringConversation=null;$('message-input').readOnly=false;$('send').disabled=false;$('compose-status').textContent='';$('message-input').value=draft.text;currentDraftId=draft.messageId;selectedMentions=Array.isArray(draft.mentions)?draft.mentions:[];drawSelectedMentions();if(!draft.replyId){saveTabDrafts();return;}const user=state.user,operation={id,generation,replyId:draft.replyId};restoringReply=operation;saveTabDrafts();$('send').disabled=true;$('compose-status').textContent='正在核对回复的消息…';void (async()=>{try{const previews=await loadSourceDetails(id,[draft.replyId]);if(user!==state.user||generation!==state.generation||state.conversation!==id||state.accessSuspended||restoringReply!==operation||replyTarget)return;if(!Array.isArray(previews)||previews.length!==1||previews[0]?.messageId!==draft.replyId||typeof previews[0].content!=='string'||typeof previews[0].senderSubjectId!=='string')throw new Error('invalid reply');replyTarget={messageId:draft.replyId,senderSubjectId:previews[0].senderSubjectId,content:previews[0].content};drawReplyTarget();}catch(error){if(user!==state.user||generation!==state.generation||state.conversation!==id||restoringReply!==operation)return;if(error.login)failure(error);else notice('原回复消息暂不可查看，已保留未发送的文字。');}finally{if(restoringReply===operation){restoringReply=null;if(user===state.user&&generation===state.generation&&state.conversation===id&&!state.accessSuspended){$('send').disabled=false;$('compose-status').textContent='';saveTabDrafts();}}}})();}
  function resetComposer(){restoringConversation=null;restoringReply=null;currentDraftId=null;composer.reset();selectedMentions=[];drawSelectedMentions();if($('mention-dialog').open)$('mention-dialog').close();replyTarget=null;drawReplyTarget();$('message-input').value='';$('message-input').readOnly=false;$('send').disabled=false;$('send').textContent='发送';$('compose-status').textContent='';show($('discard-send'),false);}
  function mayLeaveMessage(keepDraft=false){
    if(!state.conversation)return true;
    if(composer.busy()){notice('消息正在发送，请稍候。');return false;}
    if(composer.pending())return window.confirm('消息发送结果尚未确认，可能已经发出。离开后无法继续原样重试，是否离开？');
    return keepDraft||(!$('message-input').value.trim()&&!replyTarget&&!restoringReply&&!selectedMentions.length)||window.confirm('消息尚未发送，是否放弃并离开？');
  }
  const localLogout=createLocalLogout({csrf:()=>cookie('XSRF-TOKEN'),post:async token=>{
    const response=await fetch('/logout',{method:'POST',credentials:'same-origin',cache:'no-store',headers:{'X-CSRF-TOKEN':token}});return response.status;
  }});
  let guardFocus=null;
  function setSessionGuard(active){const layout=document.querySelector('.layout'),guard=$('session-guard');
    if(active){if(guard.classList.contains('hidden'))guardFocus=document.activeElement;layout.inert=true;layout.setAttribute('aria-hidden','true');show(guard,true);guard.focus();}
    else {layout.inert=false;layout.removeAttribute('aria-hidden');show(guard,false);if(guardFocus?.isConnected)guardFocus.focus({preventScroll:true});guardFocus=null;}}
  async function verifySession(){const controller=new AbortController(),timer=setTimeout(()=>controller.abort(),5000);
    try{return await api('/api/identity/me',{signal:controller.signal});}finally{clearTimeout(timer);}}
  const sessionLogoutNotifier=createSessionLogoutNotifier({current:()=>state.user,verify:verifySession,
    onChecking:()=>{setSessionGuard(true);$('session-guard-title').textContent='正在确认登录状态';$('session-guard-status').textContent='正在安全核验，请稍候。';show($('session-guard-retry'),false);},
    onValid:()=>{setSessionGuard(false);synchronize(true);},
    onInvalid:()=>{setSessionGuard(false);failure(Object.assign(new Error('此工作空间已退出，请重新登录。'),{login:true}));},
    onUnavailable:()=>{$('session-guard-title').textContent='暂时无法确认登录状态';$('session-guard-status').textContent='未发送的内容仍保留在本页面，请检查连接后重新核验。';show($('session-guard-retry'),true);$('session-guard-retry').focus();}});
  $('session-guard-retry').addEventListener('click',()=>{void sessionLogoutNotifier.recheck();});
  $('logout').addEventListener('click',()=>{void (async()=>{
    const user=state.user;if(!user||$('logout').disabled||!mayLeaveMessage()||((conversationDrafts.size||workDrafts.size)&&!window.confirm('其他会话有未完成的内容，退出后将丢失。是否继续？'))||!mayDiscardDraft()||!closeDirectory()||!closeAccount()||!closeGroup())return;
    $('logout').disabled=true;await realtime.stop();
    try{const done=await localLogout();if(state.user!==user)return;
      if(done){sessionLogoutNotifier.notify();failure(Object.assign(new Error('已退出 msgFlow。'),{login:true}));}
      else{notice('暂时无法确认退出，请检查连接后重试。');void realtime.start();}
    }finally{$('logout').disabled=false;}
  })();});
  function failure(error) {
    if(error.login){clearTabDrafts();conversationDrafts.clear();workDrafts.clear();closeDevFlowPicker(true);pickerOrigin=null;pickerCapabilityKnown=false;pickerCapabilityPending=false;pickerCapabilityGeneration++;handoffReferenceOrigin=null;show($('open-devflow-picker'),false);}
    notice(error.login?'':error.message || '服务暂时不可用，请稍后重试。');
    if (error.login) { setSessionGuard(false);void realtime.stop();conversationList.reset();state.user = null;parkedWorkDraft=null;renderParkedWorkDraft();workflowAvailable=false;workflowCapabilityKnown=false;workflowCapabilityPending=false;workflowCapabilityGeneration++;replyAvailable=false;replyCapabilityKnown=false;replyCapabilityPending=false;replyCapabilityGeneration++;replyReferences.clear();replyGeneration++;state.senderNames.clear();senderNameGeneration++;closeMessageSearch();show($('open-message-search'),false);if($('unread-dialog').open)$('unread-dialog').close();show($('open-unread'),false);if($('mention-inbox').open)$('mention-inbox').close();show($('open-mentions'),false);show($('select-mentions'),false);mentionsAvailable=false;mentionsKnown=false;mentionsPending=false;mentionsGeneration++;mentionCountPending=false;mentionCountAgain=false;mentionCountGeneration++;$('open-mentions').textContent='@我';readStateAvailable=false;readStateKnown=false;readStatePending=false;readStateGeneration++;readCountsGeneration++;show($('logout'),false);messageRecoveryGeneration++;recoveredMessage=null;show($('message-recovery'),false); state.directoryAvailable=false;directoryCapabilityKnown=false;groupCapabilityKnown=false;directoryCapabilityPending=false;groupCapabilityPending=false;directoryCapabilityGeneration++;groupCapabilityGeneration++;state.generation++; state.conversation = null; state.items = []; state.selected.clear(); resetComposer(); $('messages').replaceChildren(); clearSource(); clearDraft(); contacts.reset();closeDirectory(true);$('conversations').replaceChildren(); show($('more-conversations'),false);show($('devflow-area'), false);show($('contacts'),false);show($('open-contacts'),false);show($('open-directory-admin'),false);closeGroup(true);closeGroupMembers();show($('manage-group'),false);show($('open-group'),false);closeAccount(true);show($('open-account-admin'),false);show($('pending-cards'),false);renderDirectRecovery();show($('handoff-recovery'),false); $('account').textContent = '未连接'; $('current').textContent = '消息'; $('welcome-text').textContent = error.message; show($('chat'), false); show($('draft-button'), false); show($('welcome'), true); show($('login'), true); show($('retry-completion'),false); }
  }
  function drawConversations(items, hasMore) {
    const container=$('conversations'), focused=container.contains(document.activeElement)?document.activeElement:null;
    const created=new Set();
    const existing=new Map([...container.querySelectorAll('button')].map(button=>[button.dataset.conversationId,button]));
    const allowed=new Set(items);for(const [id,button] of existing)if(!allowed.has(id)){button.remove();existing.delete(id);}
    for(const empty of container.querySelectorAll('p.empty'))empty.remove();
    if(!items.length){const empty=document.createElement('p');empty.className='empty';empty.textContent='暂无已加入的会话';container.append(empty);}
    for(let index=0;index<items.length;index++){
      const id=items[index];let button=existing.get(id);
      if(!button){button=document.createElement('button');button.type='button';button.className='conversation';button.textContent='#  '+id;button.title=id;button.dataset.conversationId=id;button.addEventListener('click',()=>openConversation(id));created.add(button);if(state.directoryAvailable){labelRefreshTimes.set(button,Date.now());void annotateConversation(id,button);}}
      button.setAttribute('aria-current',String(id===state.conversation));const at=container.children[index];if(at!==button)container.insertBefore(button,at||null);
    }
    updateDraftMarker();refreshVisibleConversationLabels(created);if(focused?.isConnected&&document.activeElement!==focused)focused.focus({preventScroll:true});
    show($('more-conversations'),hasMore);void loadUnreadCounts();
  }
  async function directLabel(id){
    const result=await api('/api/conversations/'+encodeURIComponent(id)+'/direct-info');
    const peer=directPeer(result,state.user?.subjectId);if(!peer)throw new Error('invalid conversation');
    return peer;
  }
  async function annotateConversation(id,button){const user=state.user;if(!id||!user)return;const version=(labelVersions.get(button)||0)+1;labelVersions.set(button,version);try{const peer=await directLabel(id);if(state.user!==user||!button.isConnected||button.dataset.conversationId!==id||labelVersions.get(button)!==version)return;const label=senderName(peer.subjectId,user.subjectId,peer);button.textContent=label;button.title=label;labelUnread(button,Number.parseInt(button.dataset.unreadCount||'0',10));}catch(error){if(state.user!==user||!button.isConnected||labelVersions.get(button)!==version)return;if(error.login){failure(error);return;}try{const group=await api('/api/group-conversations/'+encodeURIComponent(id));if(state.user!==user||!button.isConnected||labelVersions.get(button)!==version)return;if(!group||group.conversationId!==id||typeof group.name!=='string'||!group.name.trim())throw new Error('invalid group');button.textContent=group.name;button.title=group.name;labelUnread(button,Number.parseInt(button.dataset.unreadCount||'0',10));}catch(groupError){if(state.user!==user||!button.isConnected||labelVersions.get(button)!==version)return;button.textContent='#  '+id;button.title=id;if(groupError.login)failure(groupError);}}}
  const labelRefreshTimes=new WeakMap();let labelScrollScheduled=false;
  function refreshVisibleConversationLabels(excluded=new Set(),force=false){
    if(!state.directoryAvailable||document.visibilityState!=='visible')return;
    const container=$('conversations'),bounds=container.getBoundingClientRect(),now=Date.now();if(bounds.height<=0)return;
    for(const button of container.querySelectorAll('button')){
      if(excluded.has(button))continue;const box=button.getBoundingClientRect();
      if(box.bottom<=bounds.top||box.top>=bounds.bottom)continue;
      if(!force&&now-(labelRefreshTimes.get(button)||0)<10000)continue;
      labelRefreshTimes.set(button,now);void annotateConversation(button.dataset.conversationId,button);
    }
  }
  $('conversations').addEventListener('scroll',()=>{if(labelScrollScheduled)return;labelScrollScheduled=true;requestAnimationFrame(()=>{labelScrollScheduled=false;refreshVisibleConversationLabels();});},{passive:true});
  async function loadSourceDetails(conversation,messageIds){return api('/api/conversations/'+encodeURIComponent(conversation)+'/messages/details',{method:'POST',body:JSON.stringify({messageIds})});}
  let senderNameGeneration=0;
  async function loadVisibleSenderNames(force=false){
    const user=state.user,id=state.conversation,generation=state.generation;if(!user||!id||!state.directoryAvailable||state.accessSuspended)return;
    const subjects=[...state.items.map(item=>item.senderSubjectId),...([...$('source-messages').querySelectorAll('.source-message')].map(item=>item.dataset.senderSubjectId)),...[...replyReferences.values()].map(item=>item.senderSubjectId),replyTarget?.senderSubjectId];const ids=[...new Set(subjects.filter(subject=>subject&&subject!==user.subjectId))].filter(subject=>force||!state.senderNames.has(subject));if(!ids.length)return;const sequence=++senderNameGeneration;
    try{const pages=[];for(let i=0;i<ids.length;i+=100)pages.push(ids.slice(i,i+100));const results=await Promise.all(pages.map(subjectIds=>api('/api/conversations/'+encodeURIComponent(id)+'/messages/senders',{method:'POST',body:JSON.stringify({subjectIds})})));if(user!==state.user||generation!==state.generation||id!==state.conversation||sequence!==senderNameGeneration)return;
      const wanted=new Set(ids),seen=new Set();for(const page of results){if(!Array.isArray(page))throw new Error('invalid senders');for(const sender of page){if(!sender||!wanted.has(sender.subjectId)||seen.has(sender.subjectId)||typeof sender.displayName!=='string'||!sender.displayName.trim()||sender.displayName.length>255||/[\u0000-\u001f\u007f]/.test(sender.displayName)||!(typeof sender.enabled==='boolean'||sender.enabled===null))throw new Error('invalid sender');seen.add(sender.subjectId);}}
      for(const subject of ids)state.senderNames.delete(subject);for(const page of results)for(const sender of page)state.senderNames.set(sender.subjectId,sender);updateSenderNames();
    }catch(error){if(user!==state.user||generation!==state.generation||id!==state.conversation||sequence!==senderNameGeneration)return;for(const subject of ids)state.senderNames.delete(subject);updateSenderNames();if(error.login)failure(error);}
  }
  function updateSenderNames(){for(const row of $('messages').querySelectorAll('.message')){const subject=row.dataset.senderSubjectId,name=senderName(subject,state.user?.subjectId,state.directPeer,state.senderNames);const sender=row.querySelector('.sender-name'),check=row.querySelector('input');if(sender){sender.textContent=name;sender.title=name;}if(check)check.setAttribute('aria-label','选择来自 '+name+' 的消息');const reply=row.querySelector('.reply-action');if(reply)reply.setAttribute('aria-label','回复来自 '+name+' 的消息');}for(const row of $('source-messages').querySelectorAll('.source-message')){const name=senderName(row.dataset.senderSubjectId,state.user?.subjectId,state.directPeer,state.senderNames),sender=row.querySelector('.source-sender');if(sender){sender.textContent=name;sender.title=name;}}drawReplyTarget();drawReplyReferences();}
  function showMentionSelector(visible){const button=$('select-mentions');if(button.classList.contains('hidden')===!visible)return;const box=$('messages'),follow=!!state.conversation&&!state.browsingHistory&&!state.accessSuspended&&state.items.length>0&&!$('chat').classList.contains('hidden')&&box.scrollHeight-box.clientHeight-box.scrollTop<=24;show(button,visible);if(follow){box.scrollTop=box.scrollHeight;void markCurrentRead();}}
  async function annotateCurrent(id,generation){const user=state.user,version=++currentLabelVersion;try{const peer=await directLabel(id);if(state.user!==user||state.generation!==generation||state.conversation!==id||currentLabelVersion!==version)return;state.directPeer=peer;show($('manage-group'),false);showMentionSelector(false);closeGroupMembers();const label=senderName(peer.subjectId,user.subjectId,peer);$('current').textContent=label;$('current').title=label;updateSenderNames();}catch(error){if(state.user!==user||state.generation!==generation||state.conversation!==id||currentLabelVersion!==version)return;state.directPeer=null;updateSenderNames();if(error.login){failure(error);return;}try{const group=await api('/api/group-conversations/'+encodeURIComponent(id));if(state.user!==user||state.generation!==generation||state.conversation!==id||currentLabelVersion!==version)return;if(!group||group.conversationId!==id||typeof group.name!=='string'||!group.name.trim())throw new Error('invalid group');$('current').textContent=group.name;$('current').title=group.name;show($('manage-group'),true);showMentionSelector(mentionsAvailable);}catch(groupError){if(state.user!==user||state.generation!==generation||state.conversation!==id||currentLabelVersion!==version)return;$('current').textContent='#  '+id;$('current').title=id;if(groupError.login)failure(groupError);}}}
  async function loadConversations(append = false) {
    await (append?conversationList.more():conversationList.refresh());
  }
  function selectedLabel() { const count = state.selected.size,label=requirementLinksAvailable?'整理需求或工作项':'生成工作项草稿'; $('draft-button').textContent = count ? `${label}（${count}）` : label; $('draft-button').disabled = !count;$('draft-title').textContent=requirementLinksAvailable?'整理研发事项':'工作项草稿'; }
  function captureMessagePosition(box, ids) {
    const top=box.getBoundingClientRect().top;
    const row=[...box.querySelectorAll('article.message')].find(node=>ids.has(node.dataset.messageId) && node.getBoundingClientRect().bottom>top);
    return row ? {id:row.dataset.messageId,offset:row.getBoundingClientRect().top-top} : null;
  }
  function restoreMessagePosition(box, anchor, fallback) {
    const row=anchor && [...box.querySelectorAll('article.message')].find(node=>node.dataset.messageId===anchor.id);
    box.scrollTop=row ? box.scrollTop+row.getBoundingClientRect().top-box.getBoundingClientRect().top-anchor.offset : fallback;
  }
  function captureMessageFocus(box) {
    const active=document.activeElement;if(!active||!box.contains(active))return null;
    const row=active.closest('article.message');if(!row)return null;
    if(active.matches('input[type="checkbox"]'))return {id:row.dataset.messageId,selector:'input[type="checkbox"]'};
    if(active.matches('.reply-action'))return {id:row.dataset.messageId,selector:'.reply-action'};
    if(active.matches('.work-item-card a'))return {id:row.dataset.messageId,selector:'.work-item-card a',href:active.getAttribute('href')};
    return null;
  }
  function restoreMessageFocus(box,focus) {
    if(!focus)return;const row=[...box.querySelectorAll('article.message')].find(node=>node.dataset.messageId===focus.id);
    const target=row&&[...row.querySelectorAll(focus.selector)].find(node=>!focus.href||node.getAttribute('href')===focus.href);
    if(target)target.focus({preventScroll:true});
  }
  function drawMessages() {
    const box = $('messages'),focus=captureMessageFocus(box); box.replaceChildren();box.classList.toggle('without-workflow',!workflowAvailable); state.cardVerifiers=[];show($('latest-messages'),state.browsingHistory);
    if (!state.items.length) { const empty = document.createElement('p'); empty.className = 'empty'; empty.textContent = '还没有消息，开始讨论吧'; box.append(empty); return; }
    if (state.hasOlder) { const older = document.createElement('button'); older.type = 'button'; older.className = 'older'; older.textContent = '加载更早消息'; older.addEventListener('click', loadOlder); box.append(older); }
    for (const item of [...state.items].reverse()) {
      const row = document.createElement('article'); row.className = 'message';row.classList.toggle('context-target',item.messageId===state.targetMessage);row.dataset.messageId=item.messageId;row.dataset.senderSubjectId=item.senderSubjectId;
      const name=senderName(item.senderSubjectId,state.user?.subjectId,state.directPeer,state.senderNames);
      const check = document.createElement('input'); check.type = 'checkbox'; check.checked = state.selected.has(item.messageId); check.setAttribute('aria-label', '选择来自 ' + name + ' 的消息');
      check.addEventListener('change', () => { if (check.checked && state.selected.size >= 20) { check.checked = false; notice('一次最多选择 20 条消息。'); return; } if (!mayDiscardDraft()) { check.checked = !check.checked; return; } check.checked ? state.selected.add(item.messageId) : state.selected.delete(item.messageId); workDrafts.delete(state.conversation);saveWorkDrafts(false);clearDraft(); selectedLabel(); });
      const body = document.createElement('div'), meta = document.createElement('div'), sender = document.createElement('strong'), time = document.createElement('time'), content = document.createElement('div');
      meta.className = 'message-meta';sender.className='sender-name'; sender.textContent = name; sender.title = name; time.textContent = new Date(item.createdAt).toLocaleString('zh-CN'); time.dateTime = item.createdAt;
      meta.append(sender, time);if(replyAvailable){const button=document.createElement('button');button.type='button';button.className='reply-action';button.textContent='回复';button.setAttribute('aria-label','回复来自 '+name+' 的消息');button.addEventListener('click',()=>selectReply(item));meta.append(button);} content.className = 'message-body';
      item.content.split('\n').forEach((line,index)=>{if(index)content.append(document.createTextNode('\n'));const label=devflowReferenceLabel(line,pickerOrigin)||devflowReferenceLabel(line,handoffReferenceOrigin);if(label){const card=document.createElement('div'),heading=document.createElement('span'),link=document.createElement('a');card.className='work-item-card';heading.className='card-label';heading.textContent='DevFlow · '+label;link.href=line;link.textContent='打开'+label;link.target='_blank';link.rel='noopener noreferrer';card.append(heading,link);content.append(card);}else content.append(document.createTextNode(line));});
      body.append(meta, content); if(workflowAvailable)row.append(check);row.append(body); box.append(row);
      if (item.content === '发布了工作项卡片') setupCard(state.conversation, item.messageId, content, state.generation);
    }
    if(state.hasNewer){const newer=document.createElement('button');newer.type='button';newer.className='older newer';newer.textContent='加载较新消息';newer.addEventListener('click',loadNewer);box.append(newer);}
    restoreMessageFocus(box,focus);void loadVisibleSenderNames();void loadReplyReferences();
  }
  function setupCard(conversation, messageId, content, generation) {
    const verify=createCardVerifier({
      request:()=>api('/api/conversations/'+encodeURIComponent(conversation)+'/messages/'+encodeURIComponent(messageId)+'/work-item-card'),
      stale:()=>generation!==state.generation||!content.isConnected||document.visibilityState!=='visible',onLogin:failure,
      show:card=>{
        content.replaceChildren();content.classList.toggle('work-item-card',card.kind!=='missing');
        if(card.kind==='loading'){content.textContent='正在核验工作项…';return;}
        if(card.kind==='restricted'){content.textContent='工作项不可查看';return;}
        if(card.kind==='unavailable'){content.textContent='工作项暂不可用，请稍后刷新。';return;}
        if(card.kind==='missing'){content.textContent='发布了工作项卡片';return;}
        const label=document.createElement('span'),link=document.createElement('a');
        label.className='card-label';label.textContent=card.type==='DEFECT'?'缺陷':'工作项';
        link.textContent=card.title;link.title=card.title;link.href=card.url;link.target='_blank';link.rel='noopener noreferrer';content.append(label,link);
      }
    });
    state.cardVerifiers.push(verify);if(document.visibilityState==='visible')void verify();else verify.hide();
  }
  async function openConversation(id, skipLatest=false, skipDraft=false) {
    if(state.conversation===id){if(!state.accessSuspended&&!skipDraft)void restoreWorkDraft(id,state.generation);return !state.accessSuspended;}
    if (!mayLeaveMessage(true) || !(canKeepWorkDraft()||mayDiscardDraft())) return false;
    keepWorkDraft();rememberComposer();
    closeDevFlowPicker(true);closeGroupMembers();show($('manage-group'),false);show($('select-mentions'),false);resetComposer();clearSource(); clearDraft(); notice(''); state.conversation = id;state.directPeer=null;state.senderNames.clear();senderNameGeneration++;replyReferences.clear();replyGeneration++; state.items = []; state.hasOlder = false; state.hasNewer = false; state.targetMessage=null; state.browsingHistory = false; state.accessSuspended=false;state.accessCheck=false;state.suspendedDraft=false; state.selected.clear(); state.generation++; $('current').textContent = '#  ' + id; $('current').title = id; show($('welcome'), false); show($('retry-completion'),false); show($('chat'), true); show($('draft-button'), workflowAvailable); selectedLabel();
    for (const node of $('conversations').querySelectorAll('button')) node.setAttribute('aria-current', String(node.dataset.conversationId === id));
    if(conversationDrafts.has(id)){restoringConversation=id;$('message-input').readOnly=true;$('send').disabled=true;$('compose-status').textContent='正在恢复未发送的内容…';}
    if(state.directoryAvailable)void annotateCurrent(id,state.generation);
    const generation=state.generation;if(skipLatest){state.browsingHistory=true;drawMessages();await revalidateConversation();}else await refreshMessages(true);if(state.conversation===id&&!state.accessSuspended){restoreComposer(id,generation);if(!skipDraft)void restoreWorkDraft(id,generation);}return state.conversation===id&&!state.accessSuspended;
  }
  let historyEpoch=0,refreshSequence=0,lastAppliedRefresh=0;
  async function refreshMessages(scroll = false, returnToLatest = false) {
    const id = state.conversation, generation = state.generation; if (!id) return; const sequence=++refreshSequence;
    try { const items = await api('/api/conversations/' + encodeURIComponent(id) + '/messages?limit=50'); if (generation !== state.generation || sequence<lastAppliedRefresh) return; if(returnToLatest&&(state.selected.size||!$('draft').classList.contains('hidden'))){notice('请先完成草稿或取消所选消息，再返回最新消息。');return;} if(!returnToLatest&&(state.browsingHistory||state.selected.size||!$('draft').classList.contains('hidden')))return; lastAppliedRefresh=sequence; if(returnToLatest){state.browsingHistory=false;state.hasNewer=false;state.targetMessage=null;} const box=$('messages'),atBottom=box.scrollHeight-box.clientHeight-box.scrollTop<=24,previousTop=box.scrollTop,anchor=captureMessagePosition(box,new Set(items.map(item=>item.messageId))); const unchanged=state.items.length===items.length&&state.items.every((item,index)=>{const next=items[index];return item.messageId===next.messageId&&item.senderSubjectId===next.senderSubjectId&&item.createdAt===next.createdAt&&item.content===next.content;}); state.items = items; state.hasOlder = items.length === 50; const visible = new Set(items.map(item => item.messageId)); let changed = false; for (const selected of state.selected) if (!visible.has(selected)) { state.selected.delete(selected); changed = true; } if (changed) clearDraft(); selectedLabel(); if(!unchanged || scroll)drawMessages(); if (scroll || (!unchanged && atBottom)) box.scrollTop = box.scrollHeight; else if(!unchanged) restoreMessagePosition(box,anchor,previousTop); void markCurrentRead(); }
    catch (error) { if (generation === state.generation && (sequence>=lastAppliedRefresh || error.login || error.status===403 || error.status===404)) handleConversationFailure(error,id,generation); }
  }
  let draftRefreshBusy=false;
  async function refreshNewDuringDraft(){
    const id=state.conversation,user=state.user,generation=state.generation,epoch=historyEpoch,first=state.items[0];
    if(draftRefreshBusy||!id||!user||!first||state.browsingHistory||state.accessSuspended||composer.busy()||!(state.selected.size||!$('draft').classList.contains('hidden')))return;
    draftRefreshBusy=true;
    try{
      const query='?limit=50&afterTime='+encodeURIComponent(first.createdAt)+'&afterId='+encodeURIComponent(first.messageId);
      const items=await api('/api/conversations/'+encodeURIComponent(id)+'/messages/after'+query);
      if(user!==state.user||generation!==state.generation||epoch!==historyEpoch||id!==state.conversation||state.browsingHistory||state.accessSuspended||state.items[0]?.messageId!==first.messageId||!(state.selected.size||!$('draft').classList.contains('hidden')))return;
      if(!Array.isArray(items)||items.length>50)throw new Error('invalid messages');
      const existing=new Set(state.items.map(item=>item.messageId)),added=items.filter(item=>!existing.has(item.messageId));if(!added.length)return;
      const box=$('messages'),atBottom=box.scrollHeight-box.clientHeight-box.scrollTop<=24,top=box.scrollTop,anchor=captureMessagePosition(box,existing);
      state.items.unshift(...added);drawMessages();if(atBottom)box.scrollTop=box.scrollHeight;else restoreMessagePosition(box,anchor,top);void markCurrentRead();
    }catch(error){if(user===state.user&&generation===state.generation&&epoch===historyEpoch)handleConversationFailure(error,id,generation);}
    finally{draftRefreshBusy=false;}
  }
  async function loadOlder() {
    const id = state.conversation, generation = state.generation, epoch=historyEpoch, last = state.items[state.items.length - 1]; if (!id || !last) return;
    state.browsingHistory = true; show($('latest-messages'), true);
    try { const query = '?limit=50&beforeTime=' + encodeURIComponent(last.createdAt) + '&beforeId=' + encodeURIComponent(last.messageId);
      const items = await api('/api/conversations/' + encodeURIComponent(id) + '/messages' + query); if (generation !== state.generation || epoch!==historyEpoch) return;
      const box=$('messages'),previousTop=box.scrollTop,existing = new Set(state.items.map(item => item.messageId)),anchor=captureMessagePosition(box,existing); state.browsingHistory = true; state.items.push(...items.filter(item => !existing.has(item.messageId))); state.hasOlder = items.length === 50; drawMessages(); restoreMessagePosition(box,anchor,previousTop);
    } catch (error) { if (generation === state.generation) handleConversationFailure(error,id,generation); }
  }
  async function loadNewer(){
    const id=state.conversation,generation=state.generation,epoch=historyEpoch,first=state.items[0];if(!id||!first||!state.hasNewer)return;
    try{const query='?limit=50&afterTime='+encodeURIComponent(first.createdAt)+'&afterId='+encodeURIComponent(first.messageId);const items=await api('/api/conversations/'+encodeURIComponent(id)+'/messages/after'+query);if(generation!==state.generation||epoch!==historyEpoch)return;
      const box=$('messages'),previousTop=box.scrollTop,existing=new Set(state.items.map(item=>item.messageId)),anchor=captureMessagePosition(box,existing);state.items.unshift(...items.filter(item=>!existing.has(item.messageId)));state.hasNewer=items.length===50;drawMessages();restoreMessagePosition(box,anchor,previousTop);
    }catch(error){if(generation===state.generation)handleConversationFailure(error,id,generation);}
  }
  async function showMessageContext(messageId){
    if(!state.conversation)return;if(state.selected.size||!$('draft').classList.contains('hidden')){notice('请先完成草稿或取消所选消息，再查看上下文。');return;}
    const id=state.conversation,generation=state.generation,link=state.sourceLink,epoch=++historyEpoch;
    try{const window=await api('/api/conversations/'+encodeURIComponent(id)+'/messages/'+encodeURIComponent(messageId)+'/context');if(generation!==state.generation||state.sourceLink!==link||epoch!==historyEpoch)return;if(state.selected.size||!$('draft').classList.contains('hidden')){notice('请先完成草稿或取消所选消息，再查看上下文。');return;}
      if(!window||!Array.isArray(window.items)||!window.items.some(x=>x.messageId===messageId)||typeof window.hasOlder!=='boolean'||typeof window.hasNewer!=='boolean')throw new Error('invalid context');
      state.items=window.items;state.hasOlder=window.hasOlder;state.hasNewer=window.hasNewer;state.targetMessage=messageId;state.browsingHistory=true;drawMessages();const row=[...$('messages').querySelectorAll('article')].find(x=>x.dataset.messageId===messageId);if(row){row.tabIndex=-1;const box=$('messages');box.scrollTop+=row.getBoundingClientRect().top-box.getBoundingClientRect().top-16;row.focus({preventScroll:true});}notice('');
    }catch(error){if(generation!==state.generation||epoch!==historyEpoch)return;if(error.status===404&&!error.login){handleConversationFailure({},id,generation);await revalidateConversation();if(generation===state.generation&&id===state.conversation&&!state.accessSuspended)notice('这条消息暂不可查看，会话仍可使用。');return;}handleConversationFailure(error,id,generation);}
  }
  function drawSourceMessages(previews){
    if(!Array.isArray(previews)||previews.some(p=>!p||typeof p.content!=='string'||typeof p.messageId!=='string'||typeof p.senderSubjectId!=='string'||typeof p.createdAt!=='string'||!Number.isFinite(Date.parse(p.createdAt))))throw new Error('unavailable');
    const list=$('source-messages'),current=[...list.children];if(current.length===previews.length&&current.every((item,i)=>item.dataset.messageId===previews[i].messageId&&item.dataset.senderSubjectId===previews[i].senderSubjectId&&item.querySelector('p')?.textContent===previews[i].content&&item.querySelector('time')?.dateTime===previews[i].createdAt))return;
    list.replaceChildren();for(const preview of previews){const item=document.createElement('div'),body=document.createElement('div'),meta=document.createElement('div'),sender=document.createElement('strong'),time=document.createElement('time'),text=document.createElement('p'),button=document.createElement('button');item.className='source-message';item.dataset.messageId=preview.messageId;item.dataset.senderSubjectId=preview.senderSubjectId;body.className='source-content';meta.className='source-meta';sender.className='source-sender';sender.textContent=senderName(preview.senderSubjectId,state.user?.subjectId,state.directPeer,state.senderNames);sender.title=sender.textContent;time.dateTime=preview.createdAt;time.textContent=new Date(preview.createdAt).toLocaleString('zh-CN');meta.append(sender,time);text.textContent=preview.content;body.append(meta,text);button.type='button';button.className='secondary source-context';button.textContent='查看上下文';button.setAttribute('aria-label','查看该消息的上下文');button.addEventListener('click',()=>void showMessageContext(preview.messageId));item.append(body,button);list.append(item);}void loadVisibleSenderNames();
  }

  function handleConversationFailure(error,id,generation){
    if(state.generation!==generation||state.conversation!==id)return;
    if(error.login){failure(error);return;}
    if(error.status===403||error.status===404){
      conversationDrafts.delete(id);workDrafts.delete(id);saveTabDrafts(false);saveWorkDrafts(false);updateDraftMarker(id);
      state.generation++;state.conversation=null;state.senderNames.clear();senderNameGeneration++;replyReferences.clear();replyGeneration++;state.items=[];state.selected.clear();state.hasOlder=false;state.browsingHistory=false;state.accessSuspended=false;
      closeGroupMembers();show($('manage-group'),false);resetComposer();$('messages').replaceChildren();clearSource();clearDraft();selectedLabel();$('current').textContent='消息';$('current').title='';
      show($('chat'),false);show($('draft-button'),false);show($('welcome'),true);$('welcome-text').textContent='无法访问该会话。';notice('会话或账号权限已变化，请联系管理员。');void loadConversations();void loadDirectoryCapabilities();return;
    }
    if(!state.accessSuspended){if(restoringReply?.id===id){rememberComposer();resetComposer();}state.suspendedDraft=!$('draft').classList.contains('hidden');state.accessSuspended=true;}
    show($('chat'),false);show($('draft'),false);show($('draft-button'),false);show($('welcome'),true);$('welcome-text').textContent='暂时无法确认会话权限。';notice('连接恢复后会重新核验，未发送内容暂时保留在本页面。');
  }
  async function revalidateConversation(){
    const id=state.conversation,generation=state.generation;if(!id||state.accessCheck)return;state.accessCheck=true;
    try{const result=await api('/api/conversations/'+encodeURIComponent(id)+'/messages?limit=1');if(generation!==state.generation||state.conversation!==id)return;if(!Array.isArray(result))throw new Error('invalid response');
      const pending=openApiPending;if(pending?.recheckSource&&pending.conversation===id){
        try{const previews=await loadSourceDetails(id,pending.messageIds);if(generation!==state.generation||state.conversation!==id||openApiPending!==pending)return;if(!Array.isArray(previews)||previews.length!==pending.messageIds.length||previews.some((item,i)=>item?.messageId!==pending.messageIds[i]))throw new Error('invalid source');}
        catch(error){if(generation!==state.generation||state.conversation!==id||openApiPending!==pending)return;if(!error.login&&error.status===404){historyEpoch++;lastAppliedRefresh=++refreshSequence;workDrafts.delete(id);saveWorkDrafts(false);updateDraftMarker(id);clearSource();clearDraft();state.selected.clear();state.items=[];state.suspendedDraft=false;state.accessSuspended=false;show($('welcome'),false);show($('chat'),true);show($('draft-button'),workflowAvailable);selectedLabel();drawMessages();notice('原讨论不可查看，无法继续交接。');void refreshMessages(true,true);return;}if(!error.login&&error.status===403)throw new Error('source access could not be verified');throw error;}
        pending.recheckSource=false;$('handoff-status').textContent='暂时无法交接，请检查原讨论后原样重试。';
      }
      if(state.accessSuspended){state.accessSuspended=false;show($('welcome'),false);show($('chat'),true);show($('draft-button'),workflowAvailable);show($('draft'),state.suspendedDraft);state.suspendedDraft=false;notice('');restoreComposer(id,generation);}}
    catch(error){handleConversationFailure(error,id,generation);}
    finally{if(generation===state.generation)state.accessCheck=false;}
  }
  async function send(event) {
    event.preventDefault(); if (composer.busy() || restoringReply || restoringConversation || !state.conversation) return;
    const raw = $('message-input').value, id = state.conversation; if (/^[\s\u001c-\u001f]*$/.test(raw)) { $('compose-status').textContent = '请输入消息内容'; return; }
    const content=(selectedMentions.length?selectedMentions.map(x=>'@'+x.displayName).join(' ')+' ':'')+raw;if(content.length>1000){$('compose-status').textContent='消息和提及成员合计不能超过 1000 字。';return;}
    $('message-input').readOnly=true;$('send').disabled=true;drawSelectedMentions();show($('discard-send'),false);$('compose-status').textContent='发送中…';
    const sending=composer.send(id,content,replyTarget?.messageId||null,selectedMentions.map(x=>x.subjectId));saveTabDrafts();drawSelectedMentions();const result=await sending;if(result.kind==='stale'||state.conversation!==id)return;
    $('send').disabled=false;drawSelectedMentions();
    if(result.kind==='sent'){resetComposer();saveTabDrafts();void loadConversations();if(state.selected.size||!$('draft').classList.contains('hidden')){notice('消息已发送。');if(state.browsingHistory)void revalidateConversation();else void refreshNewDuringDraft();return;}historyEpoch++;await refreshMessages(true,true);return;}
    if(result.error?.login){failure(result.error);return;}
    if(result.error?.status===403){$('compose-status').textContent='发送未确认，请检查连接或安全校验后原样重试。';$('send').textContent='重试发送';show($('discard-send'),true);void revalidateConversation();return;}
    if(result.error?.status===404&&selectedMentions.length){await revalidateConversation();if(state.conversation===id&&!state.accessSuspended){$('compose-status').textContent='发送未确认，群成员或原消息可能已变化；请先核对消息，再处理选中成员。';$('send').textContent='重试发送';show($('discard-send'),true);}return;}
    if(result.error?.status===404&&replyTarget){await revalidateConversation();if(state.conversation===id&&!state.accessSuspended){$('compose-status').textContent='发送未确认，原消息可能已不可查看；请先核对消息，再决定是否放弃重试。';$('send').textContent='重试发送';show($('discard-send'),true);}return;}if(result.error?.status===404){handleConversationFailure(result.error,id,state.generation);return;}
    $('compose-status').textContent='发送结果未确认，可原样重试。';$('send').textContent='重试发送';show($('discard-send'),true);
  }
  $('discard-send').addEventListener('click',()=>{if(!composer.pending()||composer.busy())return;if(!window.confirm('消息可能已经发出。放弃后再次发送可能产生重复，是否继续？'))return;composer.discard();currentDraftId=null;saveTabDrafts();drawSelectedMentions();$('message-input').readOnly=false;$('send').textContent='发送';$('compose-status').textContent='已放弃重试，请先检查消息是否已发出。';show($('discard-send'),false);});
  $('source-recreate-draft').addEventListener('click',()=>{void (async()=>{
    const link=state.sourceLink,user=state.user,id=state.conversation,generation=state.generation;
    if(!workflowAvailable||!user||!link?.recovery||link.conversationId!==id||state.accessSuspended||state.accessCheck||!mayDiscardDraft())return;
    clearDraft();const draftGeneration=state.draftGeneration,selection=[...link.messageIds];$('source-recreate-draft').disabled=true;
    try{
      const draft=await api('/api/conversations/'+encodeURIComponent(id)+'/work-item-drafts',{method:'POST',body:JSON.stringify({messageIds:selection})});
      if(user!==state.user||generation!==state.generation||draftGeneration!==state.draftGeneration||state.sourceLink!==link)return;
      if(typeof draft?.editableText!=='string')throw new Error('invalid draft');
      recoveredDraft=true;openApiSelection=selection;state.draftOriginal=draft.editableText;$('draft-text').value=draft.editableText;
      $('handoff-hint').textContent='请先在 DevFlow 核对工作项，再选择关联已有工作项。';show($('draft-truncated'),draft.truncated===true);show($('draft'),true);show($('source-recreate-draft'),false);notice('');
      const available=await loadOpenApiHandoff();if(generation!==state.generation||draftGeneration!==state.draftGeneration)return;
      if(available===false){show($('handoff-button'),false);notice('交接暂不可用，请检查连接后重试。');}
    }catch(error){if(user===state.user&&generation===state.generation&&draftGeneration===state.draftGeneration){if(error.login)failure(error);else notice(error.status===403||error.status===404?'原讨论不可访问，请检查权限。':'暂时无法整理讨论，请稍后重试。');}}
    finally{$('source-recreate-draft').disabled=false;}
  })();});
  async function makeDraft() {
    const id = state.conversation, generation = state.generation; if(workDrafts.has(id)){notice(parkedWorkDraft===id?'请先返回已有的工作项草稿。':'此会话已有工作项草稿，请点击会话恢复后继续。');return;} if (!workflowAvailable || !id || !state.selected.size || !mayDiscardDraft()) return; closeGroupMembers();clearDraft(); const draftGeneration = state.draftGeneration,selection=orderedMessageSelection(state.items,state.selected); $('draft-button').disabled = true;
    try { const draft = await api('/api/conversations/' + encodeURIComponent(id) + '/work-item-drafts', { method: 'POST', body: JSON.stringify({ messageIds: selection }) }); if (generation !== state.generation || draftGeneration !== state.draftGeneration) return; openApiSelection=selection; state.draftOriginal = draft.editableText; $('draft-text').value = draft.editableText; show($('draft-truncated'),draft.truncated===true);show($('draft'), true);saveWorkDrafts();show($('open-api-create-requirement'),!!pickerOrigin&&requirementLinksAvailable); notice(''); const openApiAvailable=await loadOpenApiHandoff();if(generation!==state.generation||draftGeneration!==state.draftGeneration)return;if(openApiAvailable===false)showLegacyHandoff(); }
    catch (error) { if (generation === state.generation && draftGeneration === state.draftGeneration) failure(error.status === 404 ? new Error('草稿不可用，或所选消息已无权访问。') : error); }
    finally { selectedLabel(); }
  }
  async function submitHandoff() {
    if(!state.user||!state.conversation||!openApiSelection.length)return;
    try {if(handoff.state().phase==='idle'&&!prepareWorkSubmission())return;await handoff.submit({tenant:state.user.tenantId,projectId:$('draft-project').value,conversationId:state.conversation,messageIds:[...openApiSelection],text:$('draft-text').value});}
    catch { $('handoff-status').textContent='请选择目标项目并检查草稿内容。'; }
  }
  $('draft-project').addEventListener('change',()=>renderHandoff()); $('handoff-button').addEventListener('click',()=>{void submitHandoff();});
  window.addEventListener('beforeunload',event=>{const editedDraft=!$('draft').classList.contains('hidden')&&!$('draft-text').disabled&&$('draft-text').value!==state.draftOriginal;if(directRequirement.hasPending()||directCreate.hasPending()||['sending','uncertain'].includes(directPublication.state().phase)||['sending','uncertain','ready'].includes(openApiPhase)||['sending','uncertain','conflict'].includes(handoff.state().phase)||composer.pending()||restoringReply||groupDraft.state().pending||groupDraft.state().busy||(conversationDrafts.size||workDrafts.size)||editedDraft||state.conversation&&($('message-input').value.trim()||selectedMentions.length)){event.preventDefault();event.returnValue='';}});
  $('draft-text').addEventListener('input',()=>{if(canKeepWorkDraft()&&!saveWorkDrafts())$('handoff-status').textContent='草稿仅保留在当前页面。';});
  $('composer').addEventListener('submit', send);$('message-input').addEventListener('input',()=>{if(state.user&&state.conversation&&!composer.pending()&&!saveTabDrafts())$('compose-status').textContent='草稿仅保留在当前页面。';}); $('message-input').addEventListener('keydown', event => { if (event.key === 'Enter' && (event.ctrlKey || event.metaKey)) { event.preventDefault(); $('composer').requestSubmit(); } });
  function returnLatest(){if(!state.conversation)return;if(state.selected.size||!$('draft').classList.contains('hidden')){notice('请先完成草稿或取消所选消息，再返回最新消息。');return;}historyEpoch++;void refreshMessages(true,true);}
  $('latest-messages').addEventListener('click',returnLatest);
  $('refresh').addEventListener('click', () => { notice(''); void revalidateMessageSearch(); refreshVisibleConversationLabels(new Set(),true);loadConversations(); if(!workflowAvailable)void loadWorkflowCapability();if(state.browsingHistory)returnLatest();else if(state.accessSuspended)void revalidateConversation();else if(state.selected.size||!$('draft').classList.contains('hidden'))void refreshNewDuringDraft();else void refreshMessages(); loadDevFlow(); if (state.sourceLink) void revalidateSource(); }); $('more-conversations').addEventListener('click', () => loadConversations(true)); $('draft-button').addEventListener('click', makeDraft); $('close-draft').addEventListener('click', () => { if (mayDiscardDraft()){workDrafts.delete(state.conversation);saveWorkDrafts(false);updateDraftMarker(state.conversation);clearDraft();} }); $('more-projects').addEventListener('click', () => { void projectPicker.next(); }); $('close-source').addEventListener('click', clearSource);
  async function loadDevFlow() {
    const user=state.user;
    try { const result = await api('/api/devflow/session'); if(!user||state.user!==user)return; $('devflow-status').textContent = result.connected ? 'DevFlow 已连接' : '工作协作'; show($('devflow-connect'), !result.connected); show($('devflow-area'), true); }
    catch (error) { if(!user||state.user!==user)return; if (error.status === 404) { show($('devflow-area'), false); return; } if (error.login) { failure(error); return; } $('devflow-status').textContent = 'DevFlow 连接暂不可用'; show($('devflow-connect'), false); show($('devflow-area'), true); }
  }
  const handoffKey = 'msgflow:discussion-return';
  window.addEventListener('storage',event=>{if(state.user&&(event.key===null||event.key?.startsWith('msgflow:message-recovery:v2:'))){messageRecoveryGeneration++;renderMessageRecovery();}});
  function renderMessageRecovery(){const records=messageRecovery.list();recoveredMessage=null;show($('message-recovery'),records.length>0);$('recover-message').textContent=`待核对发送（${records.length}）`;$('recover-message').disabled=false;$('recover-message-status').textContent='';show($('open-recovered-message'),false);}
  $('recover-message').addEventListener('click',()=>{void (async()=>{
    const item=messageRecovery.list()[0],user=state.user;if(!item||!user)return;const generation=++messageRecoveryGeneration;
    recoveredMessage=null;show($('open-recovered-message'),false);$('recover-message').disabled=true;$('recover-message-status').textContent='正在核对消息…';
    try{const result=await messageRecovery.check(item);if(generation!==messageRecoveryGeneration||state.user!==user||result.kind!=='found')return;
      recoveredMessage=item;$('recover-message-status').textContent='已找到消息，可打开会话核对。';show($('open-recovered-message'),true);}
    catch(error){if(generation!==messageRecoveryGeneration||state.user!==user)return;if(error.login){failure(error);return;}$('recover-message-status').textContent=error.status===404?'未找到可访问的消息；可能尚未送达或权限已变化。':'暂时无法核对，请稍后重试。';}
    finally{if(generation===messageRecoveryGeneration)$('recover-message').disabled=false;}
  })();});
  $('open-recovered-message').addEventListener('click',()=>{if(recoveredMessage)void openConversation(recoveredMessage.conversation);});
  $('forget-message').addEventListener('click',()=>{const item=messageRecovery.list()[0];if(item)messageRecovery.forget(item);messageRecoveryGeneration++;renderMessageRecovery();});
  const handoffRecoveryKey='msgflow:handoff-recovery';let recoveryGeneration=0;
  function handoffRecords(){
    try{const all=JSON.parse(sessionStorage.getItem(handoffRecoveryKey)||'[]');if(!Array.isArray(all)||!state.user)return [];
      return all.filter(x=>x&&x.owner===state.user.subjectId&&x.tenant===state.user.tenantId&&typeof x.projectId==='string'&&x.projectId.length>0&&x.projectId.length<=128&&!/[\u0000-\u001f\u007f]/.test(x.projectId)&&typeof x.draftId==='string'&&/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(x.draftId)).slice(0,20);
    }catch(_){return [];}
  }
  function rememberHandoff(locator){
    try{const raw=JSON.parse(sessionStorage.getItem(handoffRecoveryKey)||'[]');if(!state.user||!Array.isArray(raw)||raw.length>=20)throw new Error('unavailable');
      raw.push({owner:state.user.subjectId,tenant:locator.tenant,projectId:locator.projectId,draftId:locator.draftId});sessionStorage.setItem(handoffRecoveryKey,JSON.stringify(raw));renderHandoffRecovery();
    }catch(_){notice('无法保存草稿恢复入口，请在当前页面完成交接。');}
  }
  function forgetHandoff(item){
    try{const raw=JSON.parse(sessionStorage.getItem(handoffRecoveryKey)||'[]');if(Array.isArray(raw))sessionStorage.setItem(handoffRecoveryKey,JSON.stringify(raw.filter(x=>!x||x.owner!==item.owner||x.tenant!==item.tenant||x.projectId!==item.projectId||x.draftId!==item.draftId)));}catch(_){}
    recoveryGeneration++;renderHandoffRecovery();
  }
  const completionNotifier=createCompletionNotifier({current:()=>state.user,
    has:link=>handoffRecords().some(item=>item.projectId===link.project&&item.draftId===link.id),
    verify:link=>resolveDraftCompletion(link,(path,body)=>api(path,{method:'POST',body:JSON.stringify(body)})),
    completed:link=>{const item=handoffRecords().find(record=>record.projectId===link.project&&record.draftId===link.id);if(item){handoff.complete({tenant:item.tenant,projectId:item.projectId,draftId:item.draftId});forgetHandoff(item);}}});
  function renderHandoffRecovery(){const list=handoffRecords();show($('handoff-recovery'),list.length>0);$('recover-handoff').textContent=`待核对草稿（${list.length}）`;$('recover-handoff').disabled=false;$('recover-handoff-status').textContent='';$('recovered-handoff-link').removeAttribute('href');show($('recovered-handoff-link'),false);}
  $('recover-handoff').addEventListener('click',()=>{void (async()=>{
    const item=handoffRecords()[0],user=state.user;if(!item||!user)return;const generation=++recoveryGeneration;show($('recovered-handoff-link'),false);$('recover-handoff').disabled=true;$('recover-handoff-status').textContent='正在核对草稿…';
    try{const receipt=await handoff.recover(item);if(generation!==recoveryGeneration||state.user!==user)return;$('recovered-handoff-link').href=receipt.url;show($('recovered-handoff-link'),true);$('recover-handoff-status').textContent=`项目 ${item.projectId} 的草稿可打开。`;}
    catch(error){if(generation!==recoveryGeneration||state.user!==user)return;if(error.login){failure(error);return;}$('recover-handoff-status').textContent=error.status===404?'未找到可访问的草稿；可能尚未送达、已过期或权限已变化。':'暂时无法核对，请检查 DevFlow 连接及权限后重试。';}
    finally{if(generation===recoveryGeneration)$('recover-handoff').disabled=false;}
  })();});
  $('forget-handoff').addEventListener('click',()=>{const item=handoffRecords()[0];if(item)forgetHandoff(item);});
  const cardPendingKey = 'msgflow:pending-work-item-cards';
  function pendingCards() {
    try { const value=JSON.parse(sessionStorage.getItem(cardPendingKey)||'[]');return Array.isArray(value)?value.filter(x=>x && state.user && x.owner===state.user.subjectId && x.tenant===state.user.tenantId && parseDiscussionLink('#/discussion?'+new URLSearchParams({project:x.project,id:x.id}))):[]; } catch (_) {return [];}
  }
  function rememberCard(link) {
    try { const all=JSON.parse(sessionStorage.getItem(cardPendingKey)||'[]');const entries=Array.isArray(all)?all:[];
      if(!entries.some(x=>x && x.owner===state.user.subjectId && x.tenant===state.user.tenantId && x.project===link.project && x.id===link.id))entries.push({owner:state.user.subjectId,tenant:state.user.tenantId,project:link.project,id:link.id});
      sessionStorage.setItem(cardPendingKey,JSON.stringify(entries));
    } catch (_) { /* 当前页面仍可重试 */ }
    renderPendingCards();
  }
  function forgetCard(link) {try {const all=JSON.parse(sessionStorage.getItem(cardPendingKey)||'[]');if(Array.isArray(all))sessionStorage.setItem(cardPendingKey,JSON.stringify(all.filter(x=>!x||x.owner!==state.user.subjectId||x.tenant!==state.user.tenantId||x.project!==link.project||x.id!==link.id)));} catch (_) { /* 不影响使用 */ }renderPendingCards();}
  function renderPendingCards(){const count=pendingCards().length;$('pending-cards').textContent=`待发送卡片（${count}）`;show($('pending-cards'),count>0);}
  $('pending-cards').addEventListener('click',()=>{const pending=pendingCards()[0];if(pending)void openLinkedDiscussion(pending);});
  function updateCardRetry(link) {const pending=!!link&&pendingCards().some(x=>x.project===link.project&&x.id===link.id);show($('card-retry-area'),pending);if(pending)$('card-publish-status').textContent='工作项已创建并关联，卡片尚未确认发送。';}
  async function publishCard(link) {
    $('retry-card').disabled=true;$('card-publish-status').textContent='正在发送卡片…';show($('card-retry-area'),true);
    try {
      const result=await api('/api/work-items/'+encodeURIComponent(link.project)+'/'+encodeURIComponent(link.id)+'/discussion-card',{method:'POST',body:'{}'});
      if(!result||!['PUBLISHED','PENDING'].includes(result.status))throw new Error('invalid response');
      if(result.status==='PUBLISHED'){forgetCard(link);show($('card-retry-area'),false);notice('工作项已关联并发送卡片。');await refreshMessages();}
      else $('card-publish-status').textContent='卡片发送尚未确认，可安全重试。';
    } catch(error) {if(error.login){failure(error);return;}$('card-publish-status').textContent='卡片发送未完成，请检查连接与权限后重试。';}
    finally {$('retry-card').disabled=false;}
  }
  $('retry-card').addEventListener('click',()=>{if(state.sourceLink)void publishCard(state.sourceLink);});
  function parseReturn(hash){const requirement=parseRequirementSourceLink(hash);if(requirement)return {kind:'requirement-request',...requirement};const source=parseConversationSourceLink(hash);if(source)return {kind:'source',...source};const completion=parseDraftCompletionLink(hash);if(completion)return {kind:'completion',...completion};const discussion=parseDiscussionLink(hash);return discussion?{kind:'discussion',...discussion}:null;}
  function pendingLink() {
    const current = parseReturn(window.location.hash);
    if (current) { try { sessionStorage.setItem(handoffKey, window.location.hash); } catch (_) { /* 当前页面仍可继续 */ } return current; }
    try { return parseReturn(sessionStorage.getItem(handoffKey)); } catch (_) { return null; }
  }
  async function revalidateSource() {
    const link = state.sourceLink, generation = state.generation, conversation = state.conversation; if (!link || !conversation) return;
    try {
      const source = link.kind==='source'?link:link.kind==='requirement-source'?await api('/api/devflow/open/requirements/discussion-source/read',{method:'POST',headers:{'X-DevFlow-Api-Key':link.key},body:JSON.stringify({tenant:link.tenant,project:link.project,requirementId:link.id})}):await api('/api/work-items/' + encodeURIComponent(link.project) + '/' + encodeURIComponent(link.id) + '/discussion-source');
      if (!source || source.conversationId !== conversation || !Array.isArray(source.messageIds) || !source.messageIds.length || source.messageIds.length > 20 || source.messageIds.some(id => typeof id !== 'string' || !id)) throw new Error('unavailable');
      const previews = await loadSourceDetails(conversation,source.messageIds);
      if (generation !== state.generation || state.sourceLink !== link) return;
      if(!Array.isArray(previews)||previews.length!==source.messageIds.length||previews.some((value,i)=>!value||value.messageId!==source.messageIds[i]))throw new Error('invalid source');
      drawSourceMessages(previews);
    } catch (error) { if (generation !== state.generation || state.sourceLink !== link) return; if(link.recovery&&recoveredDraft&&(error.login||error.status===403||error.status===404))clearDraft();clearSource(); if (error.login) failure(error); else notice('关联讨论暂不可用或访问权限已变化。'); }
  }
  async function openLinkedDiscussion(link,retryCompletion=false) {
    if (!mayLeaveMessage(true) || !(canKeepWorkDraft()||mayDiscardDraft())) return false;
    keepWorkDraft();rememberComposer();resetComposer();
    clearSource(); clearDraft(); let generation = ++state.generation; state.conversation = null; clearConversationSelection(); state.items = []; state.selected.clear(); $('messages').replaceChildren();
    $('current').textContent = '消息'; $('current').title=''; $('welcome-text').textContent = '正在打开关联讨论…'; show($('chat'), false); show($('draft'), false); show($('draft-button'), false); show($('welcome'), true);
    try {
      const source = await api('/api/work-items/' + encodeURIComponent(link.project) + '/' + encodeURIComponent(link.id) + '/discussion-source');
      if (generation !== state.generation) return;
      if (!source || typeof source.conversationId !== 'string' || !Array.isArray(source.messageIds) || !source.messageIds.length || source.messageIds.length > 20 || source.messageIds.some(id => typeof id !== 'string' || !id)) throw new Error('关联讨论暂不可用。');
      const opening = openConversation(source.conversationId); generation = state.generation; await opening;
      if (generation !== state.generation) return;
      const previews = await loadSourceDetails(source.conversationId,source.messageIds);
      if (generation !== state.generation || state.conversation !== source.conversationId) return;
      drawSourceMessages(previews);
      state.sourceLink = link; show($('linked-source'), true); updateCardRetry(link); notice('');
      try { sessionStorage.removeItem(handoffKey); } catch (_) { /* 不影响查看 */ }
      if (parseReturn(window.location.hash)) history.replaceState(null, '', window.location.pathname + window.location.search);
    } catch (error) { if (generation !== state.generation) return; clearSource(); if (error.login) { failure(error); return; } $('welcome-text').textContent = '无法打开这条关联讨论。'; notice(error.status === 404 ? '无法查看关联讨论，请确认已连接 DevFlow 且拥有工作项和会话权限。' : '关联讨论暂不可用，请稍后重试。'); if(retryCompletion){show($('chat'),false);show($('draft-button'),false);show($('welcome'),true);$('retry-completion').textContent='重试关联讨论';show($('retry-completion'),true);} }
  }
  async function openSourceReference(link) {
    if(!mayLeaveMessage(true)||!(canKeepWorkDraft()||mayDiscardDraft()))return false;
    keepWorkDraft();rememberComposer();resetComposer();clearSource();clearDraft();let generation=++state.generation;state.conversation=null;clearConversationSelection();state.items=[];state.selected.clear();$('messages').replaceChildren();
    $('current').textContent='消息';$('current').title='';$('welcome-text').textContent='正在打开关联讨论…';notice('');show($('chat'),false);show($('draft-button'),false);show($('welcome'),true);show($('retry-completion'),false);
    try {
      const previews=await loadSourceDetails(link.conversationId,link.messageIds);
      if(generation!==state.generation)return;
      if(previews.some(value=>!value||typeof value.content!=='string'))throw new Error('unavailable');
      const opening=openConversation(link.conversationId);generation=state.generation;await opening;
      if(generation!==state.generation||state.conversation!==link.conversationId)return;
      drawSourceMessages(previews);
      state.sourceLink=link;show($('linked-source'),true);show($('card-retry-area'),false);notice('');
      try{sessionStorage.removeItem(handoffKey);}catch(_){}if(parseReturn(window.location.hash))history.replaceState(null,'',window.location.pathname+window.location.search);
    }catch(error){if(generation!==state.generation)return;clearSource();if(error.login){failure(error);return;}$('welcome-text').textContent='无法打开这条关联讨论。';notice(error.status===403||error.status===404?'无法查看关联讨论，请确认有该会话的访问权限。':'关联讨论暂不可用，请稍后重试。');$('retry-completion').textContent='重新打开讨论';show($('retry-completion'),true);}
  }
  async function openDraftCompletion(link) {
    if(!mayLeaveMessage(true)||!(canKeepWorkDraft()||mayDiscardDraft()))return false;
    keepWorkDraft();rememberComposer();resetComposer();
    clearSource();clearDraft();const generation=++state.generation,user=state.user;state.conversation=null;clearConversationSelection();state.items=[];state.selected.clear();$('messages').replaceChildren();
    $('current').textContent='消息';$('current').title='';$('welcome-text').textContent='正在关联原讨论…';show($('chat'),false);show($('draft-button'),false);show($('welcome'),true);show($('retry-completion'),false);
    try {
      const item=await resolveDraftCompletion(link,(path,body)=>api(path,{method:'POST',body:JSON.stringify(body)}));
      if(generation!==state.generation||state.user!==user)return;
      try{forgetCompletedHandoff(sessionStorage,user,link);recoveryGeneration++;renderHandoffRecovery();}catch(_){ /* 存储不可用不影响关联 */ }
      completionNotifier.notify(link);
      rememberCard(item);
      await openLinkedDiscussion(item,true);
      if(state.sourceLink&&state.sourceLink.project===item.project&&state.sourceLink.id===item.id)await publishCard(item);
    } catch(error) {
      if(generation!==state.generation)return;
      if(error.login){failure(error);return;}
      $('welcome-text').textContent='暂时无法关联原讨论。';
      notice(error.status===404?'请确认工作项已创建、草稿未过期，且仍有工作项和聊天权限。':error.status===403?'请确认已连接 DevFlow 并拥有项目权限。':'关联暂不可用，请稍后重试。');
      $('retry-completion').textContent='重试关联讨论';show($('retry-completion'),true);
    }
  }
  function openRequirementSource(link){if(!mayLeaveMessage(true)||!mayDiscardDraft())return false;const dialog=$('requirement-source-dialog');dialog.dataset.tenant=link.tenant;dialog.dataset.project=link.project;dialog.dataset.id=link.id;dialog.dataset.mode=link.kind==='requirement-retry'?'retry':'read';$('requirement-source-title').textContent=dialog.dataset.mode==='retry'?'重试关联需求':'查看需求讨论';$('requirement-source-submit').textContent=dialog.dataset.mode==='retry'?'重试关联':'查看讨论';$('requirement-source-key').value='';$('requirement-source-status').textContent='';if(!dialog.open)dialog.showModal();$('requirement-source-key').focus();}
  function closeRequirementSource(){const dialog=$('requirement-source-dialog');if($('requirement-source-submit').disabled)return;$('requirement-source-key').value='';delete dialog.dataset.tenant;delete dialog.dataset.project;delete dialog.dataset.id;delete dialog.dataset.mode;if(dialog.open)dialog.close();try{sessionStorage.removeItem(handoffKey);}catch(_){}if(parseRequirementSourceLink(window.location.hash))history.replaceState(null,'',window.location.pathname+window.location.search);}
  $('requirement-source-close').addEventListener('click',closeRequirementSource);
  $('requirement-source-dialog').addEventListener('cancel',event=>{event.preventDefault();closeRequirementSource();});
  $('requirement-source-form').addEventListener('submit',event=>{event.preventDefault();void (async()=>{
    const dialog=$('requirement-source-dialog'),user=state.user,key=$('requirement-source-key').value,tenant=dialog.dataset.tenant,project=dialog.dataset.project,id=dialog.dataset.id;
    if(!user||!/^dfk_[A-Za-z0-9_-]{43}$/.test(key)||!tenant||!project||!id){$('requirement-source-status').textContent='请输入有效的 DevFlow API 密钥。';return;}
    $('requirement-source-submit').disabled=true;$('requirement-source-status').textContent='正在验证权限…';
    try{
      if(dialog.dataset.mode==='retry'){
        const record=requirementRecovery.list().find(item=>item.tenant===tenant&&item.project===project&&item.workItemId===id);
        if(!record?.source||!Array.isArray(record.source.messageIds))throw new Error('Recovery unavailable');
        await api('/api/devflow/open/requirements/discussion-source/link',{method:'POST',headers:{'X-DevFlow-Api-Key':key},body:JSON.stringify({tenant,project,requirementId:id,conversationId:record.source.conversation,messageIds:record.source.messageIds})});
        if(user!==state.user||!dialog.open||dialog.dataset.id!==id)return;
        requirementRecovery.forget(record);renderRequirementRecovery();$('requirement-source-submit').disabled=false;closeRequirementSource();notice('需求已关联原讨论。');return;
      }
      const source=await api('/api/devflow/open/requirements/discussion-source/read',{method:'POST',headers:{'X-DevFlow-Api-Key':key},body:JSON.stringify({tenant,project,requirementId:id})});
      if(user!==state.user||!dialog.open||dialog.dataset.id!==id)return;
      if(!source||typeof source.conversationId!=='string'||!Array.isArray(source.messageIds)||!source.messageIds.length||source.messageIds.length>20)throw new Error('Invalid source');
      $('requirement-source-submit').disabled=false;closeRequirementSource();await openSourceReference({kind:'requirement-source',tenant,project,id,key,conversationId:source.conversationId,messageIds:source.messageIds});
    }catch(error){if(user!==state.user||!dialog.open)return;if(error.login){$('requirement-source-key').value='';$('requirement-source-submit').disabled=false;closeRequirementSource();failure(error);}else $('requirement-source-status').textContent=error.status===409?'该需求已关联其他讨论，请核对。':error.status===424?(dialog.dataset.mode==='retry'?'请先在 DevFlow 核对需求是否已创建，并确认密钥及编辑权限。':'密钥无效或没有需求访问权限。'):error.status===404?'原消息或关联讨论不可访问。':'操作暂未确认，请稍后重试。';}
    finally{$('requirement-source-submit').disabled=false;}
  })();});
  function openReturn(link){return link.kind==='requirement-request'?openRequirementSource(link):link.kind==='source'?openSourceReference(link):link.kind==='completion'?openDraftCompletion(link):openLinkedDiscussion(link);}
  $('retry-completion').addEventListener('click',()=>{const link=pendingLink();if(link&&state.user)void openReturn(link);});
  let mentionsAvailable=false,mentionsKnown=false,mentionsPending=false,mentionsGeneration=0,mentionCountPending=false,mentionCountAgain=false,mentionCountGeneration=0;
  const mentionInbox={generation:0,busy:false,checking:false,cursor:null};
  async function loadMentionCount(){const user=state.user;if(!user||!mentionsAvailable)return;if(mentionCountPending){mentionCountAgain=true;return;}const generation=++mentionCountGeneration;mentionCountPending=true;try{const value=await api('/api/mentions/unread-count');if(user!==state.user||generation!==mentionCountGeneration)return;if(!Number.isSafeInteger(value?.count)||value.count<0)throw Error('invalid count');$('open-mentions').textContent=value.count?'@我（'+(value.count>99?'99+':value.count)+'）':'@我';}catch(error){if(user!==state.user||generation!==mentionCountGeneration)return;$('open-mentions').textContent='@我';if(error.login)failure(error);}finally{if(generation===mentionCountGeneration){mentionCountPending=false;const again=mentionCountAgain;mentionCountAgain=false;if(again)void loadMentionCount();}}}
  async function loadMentionCapability(){const user=state.user;if(!user||mentionsPending)return;const generation=++mentionsGeneration;mentionsPending=true;try{const value=await api('/api/mentions/capability');if(user!==state.user||generation!==mentionsGeneration)return;if(typeof value?.available!=='boolean')throw Error('invalid capability');mentionsKnown=true;mentionsAvailable=value.available;show($('open-mentions'),mentionsAvailable);if(mentionsAvailable)void loadMentionCount();showMentionSelector(mentionsAvailable&&!!state.conversation&&!$('manage-group').classList.contains('hidden'));}catch(error){if(user!==state.user||generation!==mentionsGeneration)return;mentionsKnown=error.status===404;mentionsAvailable=false;show($('open-mentions'),false);showMentionSelector(false);if(error.login)failure(error);}finally{if(generation===mentionsGeneration)mentionsPending=false;}}
  function drawSelectedMentions(){const list=$('selected-mentions');list.replaceChildren();for(const person of selectedMentions){const b=document.createElement('button');b.type='button';b.className='secondary';b.textContent='@'+person.displayName+' ×';b.title='移除 '+person.displayName;b.setAttribute('aria-label','移除提及 '+person.displayName);b.disabled=!!composer.pending()||composer.busy();b.addEventListener('click',()=>{if(composer.pending()||composer.busy())return;selectedMentions=selectedMentions.filter(x=>x.subjectId!==person.subjectId);drawSelectedMentions();saveTabDrafts();});list.append(b);}$('select-mentions').disabled=!!composer.pending()||composer.busy();}
  $('select-mentions').addEventListener('click',()=>{void (async()=>{const user=state.user,id=state.conversation,generation=state.generation;if(!mentionsAvailable||!id||state.accessSuspended||composer.pending()||composer.busy())return;$('mention-members').replaceChildren();$('mention-select-status').textContent='正在加载群成员…';$('mention-dialog').showModal();try{const members=await api('/api/group-conversations/'+encodeURIComponent(id)+'/members');if(user!==state.user||id!==state.conversation||generation!==state.generation||!$('mention-dialog').open)return;if(!Array.isArray(members)||members.length>50||members.some(x=>!x||typeof x.subjectId!=='string'||typeof x.displayName!=='string'))throw Error('invalid members');const people=members.filter(x=>x.subjectId!==user.subjectId);$('mention-select-status').textContent=people.length?'选择需要提醒的成员，最多 20 人。':'暂无可选成员。';for(const person of people){const b=document.createElement('button');b.type='button';b.className='person-button';b.textContent=person.displayName===person.subjectId?person.displayName:person.displayName+' · '+person.subjectId;b.title=b.textContent;b.setAttribute('aria-pressed',String(selectedMentions.some(x=>x.subjectId===person.subjectId)));b.addEventListener('click',()=>{if(composer.pending()||composer.busy())return;const chosen=selectedMentions.some(x=>x.subjectId===person.subjectId);if(chosen)selectedMentions=selectedMentions.filter(x=>x.subjectId!==person.subjectId);else if(selectedMentions.length<20)selectedMentions.push({subjectId:person.subjectId,displayName:person.displayName});else{$('mention-select-status').textContent='最多选择 20 人。';return;}b.setAttribute('aria-pressed',String(!chosen));drawSelectedMentions();saveTabDrafts();});$('mention-members').append(b);}}catch(error){if(user!==state.user||generation!==state.generation||!$('mention-dialog').open)return;$('mention-members').replaceChildren();$('mention-select-status').textContent='群成员暂不可用，请稍后重试。';if(error.login)failure(error);}})();});
  $('mention-done').addEventListener('click',()=>$('mention-dialog').close());
  $('close-mention-dialog').addEventListener('click',()=>$('mention-dialog').close());$('mention-dialog').addEventListener('close',()=>{if(!$('select-mentions').classList.contains('hidden'))$('select-mentions').focus();});
  async function loadMentionInbox(reset=false){if(!state.user||!$('mention-inbox').open||mentionInbox.busy||mentionInbox.checking||(!reset&&!mentionInbox.cursor))return;const user=state.user;if(reset){mentionInbox.generation++;mentionInbox.cursor=null;$('mention-inbox-results').replaceChildren();}const generation=mentionInbox.generation,cursor=mentionInbox.cursor;mentionInbox.busy=true;$('mention-inbox-refresh').disabled=true;show($('mention-inbox-more'),false);$('mention-inbox-status').textContent='正在加载…';try{const params=new URLSearchParams({limit:'20'});if(cursor){params.set('beforeTime',cursor.createdAt);params.set('beforeConversation',cursor.conversationId);params.set('beforeMessage',cursor.messageId);}const items=await api('/api/mentions?'+params);if(user!==state.user||generation!==mentionInbox.generation||!$('mention-inbox').open)return;if(!Array.isArray(items)||items.length>20||items.some(x=>!x||typeof x.conversationId!=='string'||!x.conversationId||typeof x.messageId!=='string'||!x.messageId||typeof x.content!=='string'||typeof x.senderSubjectId!=='string'||typeof x.read!=='boolean'||!Number.isFinite(Date.parse(x.createdAt))))throw Error('invalid mentions');for(const item of items){const b=document.createElement('button'),head=document.createElement('strong'),body=document.createElement('span');b.type='button';b.className='person-button';b.dataset.conversationId=item.conversationId;b.dataset.messageId=item.messageId;head.textContent=(item.read?'已读 · ':'未读 · ')+item.senderSubjectId+' 提及了你';body.textContent=item.content;body.title=item.content;const context=document.createElement('span');context.textContent='正在读取会话…';b.append(head,context,body);void api('/api/group-conversations/'+encodeURIComponent(item.conversationId)).then(group=>{if(user!==state.user||generation!==mentionInbox.generation||!b.isConnected)return;if(!group||group.conversationId!==item.conversationId||typeof group.name!=='string')throw Error('invalid group');context.textContent=group.name;context.title=group.name;}).catch(error=>{if(user===state.user&&generation===mentionInbox.generation&&b.isConnected){b.remove();$('mention-inbox-status').textContent='部分提醒暂不可查看，请刷新重试。';if(error.login)failure(error);}});b.addEventListener('click',()=>{void (async()=>{if(state.selected.size||!$('draft').classList.contains('hidden')){notice('请先完成草稿或取消所选消息，再查看提醒。');return;}if(await openConversation(item.conversationId)&&state.user===user&&state.conversation===item.conversationId&&!state.accessSuspended){$('mention-inbox').close();await showMessageContext(item.messageId);}})();});$('mention-inbox-results').append(b);}mentionInbox.cursor=items.length===20?items.at(-1):null;show($('mention-inbox-more'),!!mentionInbox.cursor);$('mention-inbox-status').textContent=(!$('mention-inbox-results').children.length?'暂无提及你的消息。':'');}catch(error){if(user!==state.user||generation!==mentionInbox.generation)return;$('mention-inbox-results').replaceChildren();mentionInbox.cursor=null;$('mention-inbox-status').textContent='提醒暂不可用，请稍后刷新。';if(error.login)failure(error);}finally{if(generation===mentionInbox.generation){mentionInbox.busy=false;$('mention-inbox-refresh').disabled=false;}}}
  async function revalidateMentionInbox(){if(!state.user||!$('mention-inbox').open||mentionInbox.busy||mentionInbox.checking)return;const buttons=[...$('mention-inbox-results').querySelectorAll('button')];if(!buttons.length)return;const user=state.user,generation=mentionInbox.generation,expected=new Map(buttons.map(b=>[JSON.stringify([b.dataset.conversationId,b.dataset.messageId]),b.lastElementChild.textContent]));let cursor=null,scanned=0;mentionInbox.checking=true;try{while(expected.size&&scanned<buttons.length+100){const params=new URLSearchParams({limit:'20'});if(cursor){params.set('beforeTime',cursor.createdAt);params.set('beforeConversation',cursor.conversationId);params.set('beforeMessage',cursor.messageId);}const items=await api('/api/mentions?'+params);if(user!==state.user||generation!==mentionInbox.generation||!$('mention-inbox').open)return;if(!Array.isArray(items)||items.length>20||items.some(x=>!x||typeof x.conversationId!=='string'||typeof x.messageId!=='string'||typeof x.content!=='string'||!Number.isFinite(Date.parse(x.createdAt))))throw Error('invalid mentions');for(const item of items){const key=JSON.stringify([item.conversationId,item.messageId]);if(expected.get(key)===item.content)expected.delete(key);}scanned+=items.length;if(items.length<20)break;cursor=items.at(-1);}if(expected.size)throw Error('mention access changed');}catch(error){if(user!==state.user||generation!==mentionInbox.generation)return;$('mention-inbox-results').replaceChildren();mentionInbox.cursor=null;show($('mention-inbox-more'),false);if(error.login)failure(error);else $('mention-inbox-status').textContent='提醒或权限已变化，请刷新。';}finally{if(generation===mentionInbox.generation)mentionInbox.checking=false;}}
  $('open-mentions').addEventListener('click',()=>{if(!$('mention-inbox').open){$('mention-inbox').showModal();void loadMentionInbox(true);}});$('close-mention-inbox').addEventListener('click',()=>$('mention-inbox').close());$('mention-inbox').addEventListener('close',()=>{mentionInbox.generation++;mentionInbox.busy=false;mentionInbox.checking=false;mentionInbox.cursor=null;$('mention-inbox-results').replaceChildren();$('open-mentions').focus();});$('mention-inbox-more').addEventListener('click',()=>void loadMentionInbox());$('mention-inbox-refresh').addEventListener('click',()=>void loadMentionInbox(true));

  async function start() { const link = pendingLink(); try { await fetch('/api/csrf', {credentials:'same-origin',cache:'no-store',signal:AbortSignal.timeout(15000)}); state.user = await api('/api/identity/me');loadTabDrafts();loadWorkDrafts();show($('open-message-search'),true); $('account').textContent = state.user.subjectId + ' · ' + state.user.tenantId;show($('logout'),true); $('welcome-text').textContent = '从左侧选择会话，开始沟通。'; show($('login'), false);renderMessageRecovery();renderPendingCards();renderHandoffRecovery(); await Promise.all([loadConversations(), loadWorkflowCapability(),loadDevFlow(),loadPickerCapability(),loadHandoffReferenceOrigin(),loadDirectoryCapabilities(),loadAccountCapability(),loadGroupCapability(),loadReadStateCapability(),loadReplyCapability(),loadMentionCapability()]); if(state.user)void realtime.start();if (link && state.user) await openReturn(link); else {const pending=pendingCards()[0];if(pending)await openLinkedDiscussion(pending);} }
    catch (error) { $('account').textContent = '未连接'; $('welcome-text').textContent = error.message; failure(error); } }
  window.addEventListener('hashchange', () => { const hash=window.location.hash,link = pendingLink(); if (link && state.user) void Promise.resolve(openReturn(link)).then(opened=>{if(opened!==false||window.location.hash!==hash)return;try{if(sessionStorage.getItem(handoffKey)===hash)sessionStorage.removeItem(handoffKey);}catch(_){}if(parseReturn(hash))history.replaceState(null,'',window.location.pathname+window.location.search);}); });
  $('messages').addEventListener('scroll',()=>void markCurrentRead());
  function synchronize(hint=false) { if (!state.user||document.visibilityState !== 'visible') return;if(!workflowCapabilityKnown)void loadWorkflowCapability();if(!replyCapabilityKnown)void loadReplyCapability();if(!mentionsKnown)void loadMentionCapability();else if(mentionsAvailable)void loadMentionCount();if($('mention-inbox').open)void revalidateMentionInbox();if(!readStateKnown)void loadReadStateCapability();if(!pickerCapabilityKnown)void loadPickerCapability();if(!directoryCapabilityKnown)void loadDirectoryCapabilities();if(!groupCapabilityKnown)void loadGroupCapability();if(memberPanel.conversation&&!memberPanel.busy&&!memberPanel.refreshing)void refreshGroupMembers(); void revalidateMessageSearch();void revalidateUnreadInbox(); if(state.conversation){void loadVisibleSenderNames(true);void loadReplyReferences();} if(hint)void loadConversations();if (state.sourceLink) void revalidateSource(); if(state.directoryAvailable&&state.conversation)void annotateCurrent(state.conversation,state.generation);if(state.accessSuspended||composer.busy()||state.browsingHistory){if(state.conversation)void revalidateConversation();for(const verify of state.cardVerifiers)void verify();}else if(state.selected.size||!$('draft').classList.contains('hidden')){void refreshNewDuringDraft();for(const verify of state.cardVerifiers)void verify();}else if(state.conversation)void refreshMessages(); }
  document.addEventListener('visibilitychange',()=>{if(document.visibilityState!=='visible'&&$('unread-dialog').open)$('unread-dialog').close();if(document.visibilityState!=='visible'&&$('mention-inbox').open)$('mention-inbox').close();if(document.visibilityState!=='visible'&&!$('message-search').classList.contains('hidden'))closeMessageSearch();for(const verify of state.cardVerifiers){if(document.visibilityState==='visible')void verify();else verify.hide();}if(document.visibilityState==='visible')synchronize(true);});
  window.addEventListener('pagehide',()=>{void realtime.stop();});
  window.addEventListener('pageshow',event=>{if(event.persisted&&state.user)void realtime.start();});
  setInterval(synchronize, 10000);
  setInterval(()=>{if(state.user&&document.visibilityState==='visible')void loadConversations();},30000);
  start();
})();
