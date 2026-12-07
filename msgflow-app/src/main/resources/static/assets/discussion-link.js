(function (root) {
  'use strict';
  function parse(hash,route) {
    const prefix='#/'+route+'?';
    if (typeof hash !== 'string' || !hash.startsWith(prefix)) return null;
    const params = new URLSearchParams(hash.slice(prefix.length));
    if ([...params.keys()].some(key => key !== 'project' && key !== 'id') || params.getAll('project').length !== 1 || params.getAll('id').length !== 1) return null;
    const project = params.get('project'), id = params.get('id');
    if (!project || project !== project.trim() || project.length > 128 || project === '.' || project === '..' || /[\\/%\u0000-\u001f\u007f]/.test(project) || !/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(id || '')) return null;
    return { project, id };
  }
  function parseConversationSourceLink(hash){
    const prefix='#/conversation-source?';if(typeof hash!=='string'||!hash.startsWith(prefix))return null;
    const params=new URLSearchParams(hash.slice(prefix.length));if([...params.keys()].some(key=>key!=='conversation'&&key!=='message')||params.getAll('conversation').length!==1)return null;
    const conversationId=params.get('conversation'),messageIds=params.getAll('message');
    const valid=value=>typeof value==='string'&&value.trim().length>0&&value.length<=128&&!/[\u0000-\u001f\u007f]/.test(value);
    if(!valid(conversationId)||!messageIds.length||messageIds.length>20||messageIds.some(value=>!valid(value))||new Set(messageIds).size!==messageIds.length)return null;
    return {conversationId,messageIds};
  }
  function parseDiscussionLink(hash){return parse(hash,'discussion');}
  function parseRequirementSourceLink(hash){
    const prefix='#/requirement-source?';if(typeof hash!=='string'||!hash.startsWith(prefix))return null;
    const params=new URLSearchParams(hash.slice(prefix.length));if([...params.keys()].some(key=>!['tenant','project','id'].includes(key))||['tenant','project','id'].some(key=>params.getAll(key).length!==1))return null;
    const tenant=params.get('tenant'),project=params.get('project'),id=params.get('id');
    const valid=value=>typeof value==='string'&&value===value.trim()&&value.length>0&&value.length<=128&&value!=='.'&&value!=='..'&&!/[\\/%\u0000-\u001f\u007f]/.test(value);
    return valid(tenant)&&valid(project)&&/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(id||'')?{tenant,project,id}:null;
  }
  function parseDraftCompletionLink(hash){return parse(hash,'draft-completion');}
  async function resolveDraftCompletion(link,request){
    if(!link||!parseDraftCompletionLink('#/draft-completion?'+new URLSearchParams({project:link.project,id:link.id})))throw new Error('Invalid completion link');
    const result=await request('/api/discussion-draft-handoffs/'+encodeURIComponent(link.id)+'/complete',{projectId:link.project});
    if(!result||result.projectId!==link.project||typeof result.workItemId!=='string'||!/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(result.workItemId))throw new Error('Invalid completion response');
    return {project:link.project,id:result.workItemId};
  }
  function forgetCompletedHandoff(storage,user,link){
    if(!user||!user.subjectId||!user.tenantId||!link||!parseDraftCompletionLink('#/draft-completion?'+new URLSearchParams({project:link.project,id:link.id})))return;
    try {
      const key='msgflow:handoff-recovery',records=JSON.parse(storage.getItem(key)||'[]');
      if(!Array.isArray(records))return;
      storage.setItem(key,JSON.stringify(records.filter(x=>!x||x.owner!==user.subjectId||x.tenant!==user.tenantId||x.projectId!==link.project||x.draftId!==link.id)));
    } catch (_) { /* 保存不可用不影响已完成的关联 */ }
  }
  function createCompletionNotifier({open=()=>new BroadcastChannel('msgflow:handoff-completed'),current=()=>null,has=()=>false,verify=async()=>{},completed=()=>{}}={}){
    let channel;const pending=new Set();
    try{channel=open();}catch(_){return {notify:()=>{},close:()=>{}};}
    channel.onmessage=event=>{void (async()=>{
      const data=event.data;if(!data||Object.keys(data).sort().join(',')!=='id,project')return;
      const link=parseDraftCompletionLink('#/draft-completion?'+new URLSearchParams(data)),user=current();
      if(!link||!user||!has(link,user))return;
      const key=link.project+'\u0000'+link.id;if(pending.has(key)||pending.size>=20)return;pending.add(key);
      try{await verify(link);if(current()===user&&has(link,user))completed(link,user);}catch(_){/* 保留恢复入口以便重试 */}finally{pending.delete(key);}
    })();};
    return {notify:link=>{try{if(link&&parseDraftCompletionLink('#/draft-completion?'+new URLSearchParams({project:link.project,id:link.id})))channel.postMessage({project:link.project,id:link.id});}catch(_){/* 跨页面通知不可用时仍可手动处理 */}},close:()=>channel.close()};
  }
  if (typeof module !== 'undefined' && module.exports) module.exports = { parseConversationSourceLink,parseRequirementSourceLink,parseDiscussionLink,parseDraftCompletionLink,resolveDraftCompletion,forgetCompletedHandoff,createCompletionNotifier };
  else {root.parseConversationSourceLink=parseConversationSourceLink;root.parseRequirementSourceLink=parseRequirementSourceLink;root.parseDiscussionLink = parseDiscussionLink;root.parseDraftCompletionLink = parseDraftCompletionLink;root.resolveDraftCompletion=resolveDraftCompletion;root.forgetCompletedHandoff=forgetCompletedHandoff;root.createCompletionNotifier=createCompletionNotifier;}
})(globalThis);
