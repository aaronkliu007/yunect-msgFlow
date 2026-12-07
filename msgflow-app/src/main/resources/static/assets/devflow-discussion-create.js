(function(root,factory){if(typeof module==='object'&&module.exports)module.exports=factory();else Object.assign(root,factory());})(typeof globalThis!=='undefined'?globalThis:this,function(){
  'use strict';
  function createDiscussionCreate({send,makeId,onChange=()=>{},onPending=()=>{},onLinked=()=>{}}){
    let pending=null,generation=0,current={phase:'idle',workItemId:null};
    function update(phase,workItemId=null){current={phase,workItemId};onChange({...current});}
    function reset(){generation++;pending=null;update('idle');}
    async function submit(input){
      if(current.phase==='sending'||current.phase==='linked')return;
      if(!pending){
        if(!input||!/^dfk_[A-Za-z0-9_-]{43}$/.test(input.key)||!input.tenant||!input.project||!input.grantId||!input.secret||!input.title?.trim()||input.title.length>255||!['TASK','DEFECT'].includes(input.type)||typeof input.description!=='string')throw new Error('Invalid request');
        pending={key:input.key,request:{tenant:input.tenant,project:input.project,confirmation:{grantId:input.grantId,secret:input.secret,workItemId:makeId(),title:input.title,type:input.type,description:input.description}}};
        try{onPending({tenant:input.tenant,project:input.project,workItemId:pending.request.confirmation.workItemId});}catch(_){/* 不阻断当前交接 */}
      }
      const value=pending,seq=generation;update('sending',value.request.confirmation.workItemId);
      try{const result=await send(value.key,value.request);if(seq!==generation)return;
        if(!result||result.workItemId!==value.request.confirmation.workItemId||!['LINKED','CREATED_PENDING'].includes(result.state))throw new Error('Invalid response');
        if(result.state==='LINKED'){pending=null;try{onLinked({tenant:value.request.tenant,project:value.request.project,workItemId:result.workItemId});}catch(_){/* 不改变已确认结果 */}update('linked',result.workItemId);}else update('pending',result.workItemId);
      }catch(error){if(seq!==generation)return;update(error?.status===409?'conflict':'uncertain',value.request.confirmation.workItemId);}
    }
    return {submit,reset,state:()=>({...current}),hasPending:()=>pending!==null};
  }
  return {createDiscussionCreate};
});
