((root,factory)=>{
  if(typeof module==='object'&&module.exports)module.exports=factory();else root.createDraftHandoff=factory().createDraftHandoff;
})(typeof globalThis==='object'?globalThis:this,()=>{
  'use strict';
  const uuid=/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
  function validUrl(value,tenant,project,id){
    try {
      const u=new URL(value),local=['localhost','127.0.0.1','[::1]'].includes(u.hostname.toLowerCase());
      if(!(u.protocol==='https:'||local&&u.protocol==='http:')||u.username||u.password||u.pathname!=='/'||u.search||!u.hash.startsWith('#/discussion-draft?'))return false;
      const p=new URLSearchParams(u.hash.slice('#/discussion-draft?'.length));
      return [...p.keys()].every(key=>['tenant','project','id'].includes(key))&&['tenant','project','id'].every(key=>p.getAll(key).length===1)
        &&p.get('tenant')===tenant&&p.get('project')===project&&p.get('id')===id;
    } catch {return false;}
  }
  function createDraftHandoff({send,makeId,onChange=()=>{},onPending=()=>{},recover=async()=>{throw new Error('Unavailable')}}){
    let generation=0,pending=null,readyLocator=null,current={phase:'idle',url:null,status:null,login:false};
    function update(next){current=next;onChange({...current});}
    function reset(){generation++;pending=null;readyLocator=null;update({phase:'idle',url:null,status:null,login:false});}
    function complete(locator){
      if(current.phase==='ready'&&readyLocator&&locator&&locator.tenant===readyLocator.tenant&&locator.projectId===readyLocator.projectId&&locator.draftId===readyLocator.draftId){
        readyLocator=null;update({phase:'completed',url:null,status:null,login:false});
      }
    }
    async function submit(input){
      if(['sending','ready','completed'].includes(current.phase))return;
      if(!pending){
        if(!input||typeof input.tenant!=='string'||!input.tenant||typeof input.projectId!=='string'||!input.projectId||typeof input.conversationId!=='string'||!input.conversationId
          ||typeof input.text!=='string'||input.text.length>16384||new TextEncoder().encode(input.text).length>65532||!Array.isArray(input.messageIds)||!input.messageIds.length||input.messageIds.length>20||input.messageIds.some(id=>typeof id!=='string'||!id)||new Set(input.messageIds).size!==input.messageIds.length)throw new Error('Invalid draft');
        const id=makeId();if(!uuid.test(id))throw new Error('Invalid draft identifier');
        pending={tenant:input.tenant,body:{draftId:id,projectId:input.projectId,conversationId:input.conversationId,messageIds:[...input.messageIds],text:input.text}};
        onPending({tenant:input.tenant,projectId:input.projectId,draftId:id});
      }
      const request=pending,version=generation;update({phase:'sending',url:null,status:null,login:false});
      try {
        const result=await send(request.body);if(version!==generation)return;
        if(!result||result.draftId!==request.body.draftId||result.projectId!==request.body.projectId||typeof result.url!=='string'
          ||!validUrl(result.url,request.tenant,request.body.projectId,request.body.draftId))throw new Error('Invalid destination');
        readyLocator={tenant:request.tenant,projectId:request.body.projectId,draftId:request.body.draftId};pending=null;update({phase:'ready',url:result.url,status:null,login:false});
      } catch(error) {
        if(version!==generation)return;
        const status=typeof error?.status==='number'?error.status:null,login=error?.login===true;
        const denied=[400,403,404].includes(status)||login;
        if(denied)pending=null;
        update({phase:denied?'denied':status===409?'conflict':'uncertain',url:null,status,login});
      }
    }
    async function recoverLocator(locator){
      if(!locator||typeof locator.tenant!=='string'||!locator.tenant||typeof locator.projectId!=='string'||!locator.projectId||typeof locator.draftId!=='string'||!uuid.test(locator.draftId))throw new Error('Invalid locator');
      const result=await recover({tenant:locator.tenant,projectId:locator.projectId,draftId:locator.draftId});
      if(!result||result.draftId!==locator.draftId||result.projectId!==locator.projectId||!validUrl(result.url,locator.tenant,locator.projectId,locator.draftId))throw new Error('Invalid destination');
      return result;
    }
    return {submit,reset,complete,recover:recoverLocator,state:()=>({...current})};
  }
  return {createDraftHandoff};
});
