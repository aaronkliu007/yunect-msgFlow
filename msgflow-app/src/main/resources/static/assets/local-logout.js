(function(root,factory){if(typeof module==='object'&&module.exports)module.exports=factory();else {const api=factory();root.createLocalLogout=api.createLocalLogout;root.createSessionLogoutNotifier=api.createSessionLogoutNotifier;}})(typeof globalThis==='object'?globalThis:this,()=>{
  'use strict';
  function createLocalLogout({csrf,post}){return async()=>{try{const token=csrf();if(typeof token!=='string'||!token)return false;return await post(token)===204;}catch(_){return false;}};}
  function createSessionLogoutNotifier({open=()=>new BroadcastChannel('msgflow:session-ended'),current=()=>null,verify=async()=>{},onChecking=()=>{},onValid=()=>{},onInvalid=()=>{},onUnavailable=()=>{}}={}){
    let channel,checking=false,closed=false;try{channel=open();}catch(_){channel=null;}
    async function recheck(){
      const user=current();if(closed||!user||checking)return;checking=true;onChecking();
      try{const result=await verify();if(current()!==user)return;
        if(!result||typeof result.subjectId!=='string'||typeof result.tenantId!=='string')throw new Error('Invalid identity response');
        if((user.issuer!==undefined||result.issuer!==undefined)&&(typeof user.issuer!=='string'||typeof result.issuer!=='string'))throw new Error('Invalid issuer');
        if(result.subjectId!==user.subjectId||result.tenantId!==user.tenantId||result.issuer!==user.issuer)onInvalid();else onValid();
      }catch(error){if(current()!==user)return;if(error?.login)onInvalid();else onUnavailable();}
      finally{checking=false;}
    }
    if(channel)channel.onmessage=event=>{if(event.data==='session-ended')void recheck();};
    return {notify:()=>{try{channel?.postMessage('session-ended');}catch(_){}},recheck,close:()=>{closed=true;channel?.close();}};
  }
  return {createLocalLogout,createSessionLogoutNotifier};
});
