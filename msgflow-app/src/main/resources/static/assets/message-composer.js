(function(root){
  'use strict';
  function createMessageComposer({makeId,send,onPending=()=>{},onSent=()=>{},timeoutMs=15000}) {
    let pending=null,busy=false,generation=0,controller=null;
    async function submit(conversation,content,replyTo=null,recipients=[]){
      if(!Array.isArray(recipients))return {kind:'locked'};
      if(busy)return {kind:'busy'};
      if(pending&&(pending.conversation!==conversation||pending.content!==content||(pending.replyTo||null)!==replyTo||JSON.stringify(pending.recipients||[])!==JSON.stringify(recipients)))return {kind:'locked'};
      if(!pending){pending={conversation,content,messageId:makeId(),...(replyTo?{replyTo}:{}),...(recipients.length?{recipients:[...recipients]}:{})};try{onPending({conversation,messageId:pending.messageId});}catch(_){/* 不影响发送 */}}
      const current=generation,request=pending,attempt=new AbortController();let timer;controller=attempt;busy=true;
      try{await Promise.race([send({...request},attempt.signal),new Promise((_,reject)=>{timer=setTimeout(()=>{attempt.abort();reject(new Error('send timed out'));},timeoutMs);})]);if(current!==generation)return {kind:'stale'};pending=null;try{onSent({conversation:request.conversation,messageId:request.messageId});}catch(_){/* 不影响发送 */}return {kind:'sent'};}
      catch(error){if(current!==generation)return {kind:'stale'};return {kind:'uncertain',error};}
      finally{clearTimeout(timer);if(controller===attempt)controller=null;if(current===generation)busy=false;}
    }
    function discard(){if(busy)return false;pending=null;return true;}
    function reset(){generation++;controller?.abort();controller=null;pending=null;busy=false;}
    return {send:submit,pending:()=>pending&&({...pending}),busy:()=>busy,discard,reset};
  }
  if(typeof module==='object'&&module.exports)module.exports={createMessageComposer};
  else root.createMessageComposer=createMessageComposer;
})(typeof globalThis!=='undefined'?globalThis:this);
