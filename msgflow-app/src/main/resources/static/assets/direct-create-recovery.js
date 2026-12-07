(function(root,factory){if(typeof module==='object'&&module.exports)module.exports=factory();else root.createDirectRecovery=factory().createDirectRecovery;})(typeof globalThis==='object'?globalThis:this,()=>{
  'use strict';
  const key='msgflow:direct-create-recovery',uuid=/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
  const safe=(x,max)=>typeof x==='string'&&x.length>0&&x.length<=max&&x===x.trim()&&!/[\u0000-\u001f\u007f/\\%]/.test(x)&&x!=='.'&&x!=='..';
  const identitySafe=(x,max)=>typeof x==='string'&&x.trim().length>0&&x.length<=max&&!/[\u0000-\u001f\u007f]/.test(x);
  function safeOrigin(value){try{const u=new URL(value);return u.origin===value&&!u.username&&!u.password&&(u.protocol==='https:'||(u.protocol==='http:'&&['localhost','127.0.0.1','[::1]'].includes(u.hostname)));}catch(_){return false;}}
  const validSource=x=>x&&safe(x.conversation,128)&&(x.messageIds===undefined?safe(x.messageId,128):(Array.isArray(x.messageIds)&&x.messageIds.length>0&&x.messageIds.length<=20&&x.messageIds.every(id=>safe(id,128))&&new Set(x.messageIds).size===x.messageIds.length));
  const valid=x=>x&&identitySafe(x.owner,255)&&identitySafe(x.ownerTenant,128)&&safeOrigin(x.origin)&&safe(x.tenant,128)&&safe(x.project,128)&&typeof x.workItemId==='string'&&uuid.test(x.workItemId)&&(x.source===undefined||validSource(x.source));
  function createDirectRecovery({store,current,origin}){
    function all(){const records=JSON.parse(store.getItem(key)||'[]');if(!Array.isArray(records))throw new Error('Invalid records');return records;}
    function owned(x,user,host){return valid(x)&&x.owner===user?.subjectId&&x.ownerTenant===user?.tenantId&&x.origin===host;}
    function list(){try{const user=current(),host=origin();if(!user||!safeOrigin(host))return [];return all().filter(x=>owned(x,user,host)).slice(0,20);}catch(_){return [];}}
    function record(input){try{const user=current(),item={owner:user?.subjectId,ownerTenant:user?.tenantId,origin:origin(),tenant:input?.tenant,project:input?.project,workItemId:input?.workItemId};if(validSource(input?.source))item.source=Array.isArray(input.source.messageIds)?{conversation:input.source.conversation,messageIds:[...input.source.messageIds]}:{conversation:input.source.conversation,messageId:input.source.messageId};if(!valid(item))return false;
      const records=all();if(records.some(x=>owned(x,user,item.origin)&&x.tenant===item.tenant&&x.project===item.project&&x.workItemId===item.workItemId))return true;
      if(records.length>=20)return false;records.push(item);store.setItem(key,JSON.stringify(records));return true;
    }catch(_){return false;}}
    function forget(item){try{const user=current(),host=origin();if(!owned(item,user,host))return;store.setItem(key,JSON.stringify(all().filter(x=>!owned(x,user,host)||x.tenant!==item.tenant||x.project!==item.project||x.workItemId!==item.workItemId)));}catch(_){/* 不影响当前操作 */}}
    return {record,list,forget};
  }
  return {createDirectRecovery};
});
