(function(root,factory){
  if(typeof module==='object'&&module.exports)module.exports=factory(require('./direct-create-recovery.js').createDirectRecovery);
  else root.createDurableDirectRecovery=factory(root.createDirectRecovery).createDurableDirectRecovery;
})(typeof globalThis!=='undefined'?globalThis:this,function(createDirectRecovery){
  'use strict';
  const prefix='msgflow:direct-create:v2:';
  function createDurableDirectRecovery({persistent,session,current,origin}){
    let last='none';
    function context(){const user=current(),host=origin();if(!user||typeof user.issuer!=='string'||!user.issuer.trim()||user.issuer.length>2048||/[\u0000-\u001f\u007f]/.test(user.issuer))return null;return {user,host};}
    function normalize(input,ctx){let stored=null;const temp={getItem:()=>stored,setItem:(_key,value)=>{stored=value;}};const flow=createDirectRecovery({store:temp,current:()=>ctx.user,origin:()=>ctx.host});if(!flow.record(input))return null;return JSON.parse(stored)[0];}
    function keyFor(item,ctx){return prefix+encodeURIComponent(JSON.stringify([ctx.user.issuer,ctx.user.tenantId,ctx.user.subjectId,ctx.host,item.tenant,item.project,item.workItemId]));}
    function read(store,ctx){const out=[];try{for(let i=0;i<store.length;i++){const key=store.key(i);if(typeof key!=='string'||!key.startsWith(prefix))continue;try{const value=JSON.parse(store.getItem(key));if(!value||value.ownerIssuer!==ctx.user.issuer||value.owner!==ctx.user.subjectId||value.ownerTenant!==ctx.user.tenantId||value.origin!==ctx.host)continue;const normalized=normalize(value,ctx);if(!normalized||key!==keyFor(normalized,ctx))continue;out.push({...normalized,ownerIssuer:ctx.user.issuer});}catch(_){/* 忽略损坏的单条记录 */}}}catch(_){/* 存储不可用时继续检查当前标签页 */}return out;}
    function list(){const ctx=context();if(!ctx)return [];try{const seen=new Set(),result=[];for(const item of [...read(persistent,ctx),...read(session,ctx)]){const key=keyFor(item,ctx);if(!seen.has(key)){seen.add(key);result.push(item);}}return result;}catch(_){return [];}}
    function record(input){last='none';const ctx=context();if(!ctx)return false;try{const item=normalize(input,ctx);if(!item)return false;const key=keyFor(item,ctx),existing=list();if(existing.some(x=>keyFor(x,ctx)===key)){last=read(persistent,ctx).some(x=>keyFor(x,ctx)===key)?'durable':'session';return true;}if(existing.length>=20)return false;const value=JSON.stringify({...item,ownerIssuer:ctx.user.issuer});try{persistent.setItem(key,value);last='durable';return true;}catch(_){try{session.setItem(key,value);last='session';return true;}catch(_){return false;}}}catch(_){return false;}}
    function forget(item){const ctx=context();if(!ctx||!item||item.ownerIssuer!==ctx.user.issuer||item.owner!==ctx.user.subjectId||item.ownerTenant!==ctx.user.tenantId||item.origin!==ctx.host)return;try{const normalized=normalize(item,ctx);if(!normalized)return;const key=keyFor(normalized,ctx);try{persistent.removeItem(key);}catch(_){}try{session.removeItem(key);}catch(_){}}catch(_){/* 不影响当前操作 */}}
    return {record,list,forget,lastMode:()=>last};
  }
  return {createDurableDirectRecovery};
});
