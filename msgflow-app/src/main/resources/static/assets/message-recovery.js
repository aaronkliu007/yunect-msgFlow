(function(root,factory){if(typeof module==='object'&&module.exports)module.exports=factory();else root.createMessageRecovery=factory().createMessageRecovery;})(typeof globalThis==='object'?globalThis:this,()=>{
  'use strict';
  const key='msgflow:message-recovery',uuid=/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
  const safe=(s,max)=>typeof s==='string'&&s.length>0&&s.length<=max&&!/[\u0000-\u001f\u007f]/.test(s);
  const valid=x=>x&&safe(x.owner,255)&&safe(x.tenant,128)&&safe(x.conversation,128)&&typeof x.messageId==='string'&&uuid.test(x.messageId);
  function createMessageRecovery({store,current,read=async()=>{throw new Error('Unavailable')}}){
    function all(){const value=JSON.parse(store.getItem(key)||'[]');if(!Array.isArray(value))throw new Error('Invalid records');return value;}
    function list(){try{const user=current();if(!user)return [];return all().filter(x=>valid(x)&&x.owner===user.subjectId&&x.tenant===user.tenantId).slice(0,20);}catch(_){return [];}}
    function record(input){try{const user=current(),item={owner:user?.subjectId,tenant:user?.tenantId,conversation:input?.conversation,messageId:input?.messageId};if(!valid(item))return false;
      const records=all();if(records.some(x=>valid(x)&&x.owner===item.owner&&x.tenant===item.tenant&&x.conversation===item.conversation&&x.messageId===item.messageId))return true;
      if(records.length>=20)return false;records.push(item);store.setItem(key,JSON.stringify(records));return true;
    }catch(_){return false;}}
    function forget(item){try{const user=current();if(!user||!valid(item)||item.owner!==user.subjectId||item.tenant!==user.tenantId)return;
      store.setItem(key,JSON.stringify(all().filter(x=>!x||x.owner!==item.owner||x.tenant!==item.tenant||x.conversation!==item.conversation||x.messageId!==item.messageId)));
    }catch(_){/* 不影响聊天 */}}
    async function check(item){const user=current();if(!user||!valid(item)||item.owner!==user.subjectId||item.tenant!==user.tenantId||!list().some(x=>x.conversation===item.conversation&&x.messageId===item.messageId))throw new Error('Invalid record');
      const result=await read({conversation:item.conversation,messageId:item.messageId});if(current()!==user||!list().some(x=>x.conversation===item.conversation&&x.messageId===item.messageId))return {kind:'stale'};
      if(!result||result.messageId!==item.messageId||typeof result.content!=='string')throw new Error('Invalid response');return {kind:'found'};
    }
    return {record,list,forget,check};
  }
  return {createMessageRecovery};
});
