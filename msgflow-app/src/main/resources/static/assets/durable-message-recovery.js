(function(root,factory){
  if(typeof module==='object'&&module.exports)module.exports=factory(require('./message-recovery.js').createMessageRecovery);
  else root.createDurableMessageRecovery=factory(root.createMessageRecovery).createDurableMessageRecovery;
})(typeof globalThis!=='undefined'?globalThis:this,function(createMessageRecovery){
  'use strict';
  const prefix='msgflow:message-recovery:v2:';
  function createDurableMessageRecovery({persistent,session,current,read}){
    let last='none';
    function context(){const user=current();if(!user||typeof user.issuer!=='string'||!user.issuer.trim()||user.issuer.length>2048||/[\u0000-\u001f\u007f]/.test(user.issuer))return null;return user;}
    function normalize(input,user){let stored=null;const store={getItem:()=>stored,setItem:(_key,value)=>{stored=value;}};const flow=createMessageRecovery({store,current:()=>user});if(!flow.record(input))return null;return JSON.parse(stored)[0];}
    function keyFor(item,user){return prefix+encodeURIComponent(JSON.stringify([user.issuer,user.tenantId,user.subjectId,item.conversation,item.messageId]));}
    function readStore(store,user){const result=[];try{for(let i=0;i<store.length;i++){const key=store.key(i);if(typeof key!=='string'||!key.startsWith(prefix))continue;try{const value=JSON.parse(store.getItem(key));if(!value||value.ownerIssuer!==user.issuer||value.owner!==user.subjectId||value.tenant!==user.tenantId)continue;const item=normalize(value,user);if(!item||key!==keyFor(item,user))continue;result.push({...item,ownerIssuer:user.issuer});}catch(_){/* 忽略损坏的单条记录 */}}}catch(_){/* 存储不可用时继续检查当前标签页 */}return result;}
    function list(){const user=context();if(!user)return [];try{const seen=new Set(),result=[];for(const item of [...readStore(persistent,user),...readStore(session,user)]){const key=keyFor(item,user);if(!seen.has(key)){seen.add(key);result.push(item);}}return result;}catch(_){return [];}}
    function record(input){last='none';const user=context();if(!user)return false;try{const item=normalize(input,user);if(!item)return false;const key=keyFor(item,user),existing=list();if(existing.some(x=>keyFor(x,user)===key)){last=readStore(persistent,user).some(x=>keyFor(x,user)===key)?'durable':'session';return true;}if(existing.length>=20)return false;const value=JSON.stringify({...item,ownerIssuer:user.issuer});try{persistent.setItem(key,value);last='durable';return true;}catch(_){try{session.setItem(key,value);last='session';return true;}catch(_){return false;}}}catch(_){return false;}}
    function forget(item){const user=context();if(!user||!item||item.ownerIssuer!==user.issuer||item.owner!==user.subjectId||item.tenant!==user.tenantId)return;try{const normalized=normalize(item,user);if(!normalized)return;const key=keyFor(normalized,user);try{persistent.removeItem(key);}catch(_){}try{session.removeItem(key);}catch(_){}}catch(_){/* 不影响聊天 */}}
    async function check(item){const user=context();if(!user||!item||item.ownerIssuer!==user.issuer||item.owner!==user.subjectId||item.tenant!==user.tenantId||!list().some(x=>keyFor(x,user)===keyFor(item,user)))throw new Error('Invalid record');const result=await read({conversation:item.conversation,messageId:item.messageId});if(current()!==user||!list().some(x=>keyFor(x,user)===keyFor(item,user)))return {kind:'stale'};if(!result||result.messageId!==item.messageId||typeof result.content!=='string')throw new Error('Invalid response');return {kind:'found'};}
    return {record,list,forget,check,lastMode:()=>last};
  }
  return {createDurableMessageRecovery};
});
