(function(root,factory){if(typeof module==='object'&&module.exports)module.exports=factory();else Object.assign(root,factory());})(typeof globalThis!=='undefined'?globalThis:this,function(){
  'use strict';
  function createRequirementFromDiscussion({makeId,verifyMessages,create,link,onChange=()=>{},onPending=()=>{},onLinked=()=>{}}){
    let pending=null,generation=0,current={phase:'idle',id:null};
    function update(phase,id=null){current={phase,id};onChange({...current});}
    function reset(){generation++;pending=null;update('idle');}
    async function submit(input){
      if(current.phase==='sending'||current.phase==='linked')return;
      if(!pending){
        if(!input||!/^dfk_[A-Za-z0-9_-]{43}$/.test(input.key)||!input.tenant||!input.project||!input.conversation||!Array.isArray(input.messageIds)||!input.messageIds.length||input.messageIds.length>20||!input.title?.trim()||input.title.length>255||typeof input.description!=='string')throw new Error('Invalid request');
        pending={key:input.key,tenant:input.tenant,project:input.project,id:makeId(),title:input.title,description:input.description,conversation:input.conversation,messageIds:[...input.messageIds]};
        try{onPending({tenant:pending.tenant,project:pending.project,id:pending.id,source:{conversation:pending.conversation,messageIds:[...pending.messageIds]}});}catch(_){/* 当前操作仍可继续 */}
      }
      const value=pending,seq=generation;update('sending',value.id);
      try {
        await verifyMessages(value.conversation,value.messageIds);if(seq!==generation)return;
        const result=await create(value.key,{tenant:value.tenant,project:value.project,id:value.id,title:value.title,description:value.description});if(seq!==generation)return;
        if(!result||result.id!==value.id||result.title!==value.title||result.version!==1)throw new Error('Invalid response');
        await link(value.key,{tenant:value.tenant,project:value.project,requirementId:value.id,conversationId:value.conversation,messageIds:value.messageIds});if(seq!==generation)return;
        pending=null;try{onLinked({tenant:value.tenant,project:value.project,id:value.id});}catch(_){}update('linked',value.id);
      }catch(error){if(seq!==generation)return;update(error?.status===409?'conflict':error?.status===404?'unavailable':error?.status===424?'denied':'uncertain',value.id);}
    }
    return {submit,reset,state:()=>({...current}),hasPending:()=>pending!==null};
  }
  return {createRequirementFromDiscussion};
});
