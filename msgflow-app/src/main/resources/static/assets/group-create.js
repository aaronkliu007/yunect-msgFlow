(function(root){
  'use strict';
  function createGroupDraft({send,makeId}) {
    let people=[],pending=null,busy=false,generation=0;
    const valid=v=>typeof v==='string'&&v.trim().length>0&&v.length<=255&&!/[\u0000-\u001f\u007f]/.test(v);
    function state(){return {people:people.map(p=>({...p})),pending:!!pending,busy};}
    function add(person){if(busy||pending||!person||!valid(person.subjectId)||!valid(person.displayName)||people.length>=49||people.some(p=>p.subjectId===person.subjectId))throw new Error('Invalid member');people.push({subjectId:person.subjectId,displayName:person.displayName});}
    function remove(id){if(busy||pending)throw new Error('Group request pending');people=people.filter(p=>p.subjectId!==id);}
    function reset(force=false){if(busy&&!force)throw new Error('Group request pending');generation++;people=[];pending=null;busy=false;}
    async function submit(name){
      if(busy)return {kind:'busy'};
      if(!pending){if(typeof name!=='string'||!name.trim()||name!==name.trim()||name.length>128||people.length<2)throw new Error('Invalid group');pending={operationId:makeId(),name,memberIds:people.map(p=>p.subjectId)};}
      const request=pending,current=generation;busy=true;
      try{const receipt=await send(request);if(current!==generation)return {kind:'stale'};if(!receipt||receipt.conversationId!==request.operationId)throw new Error('Invalid group receipt');pending=null;return {kind:'created',conversationId:receipt.conversationId};}
      catch(error){if(current!==generation)return {kind:'stale'};if(error.login){pending=null;return {kind:'login',error};}if([400,403,404,409].includes(error.status)){pending=null;return {kind:'denied',status:error.status};}return {kind:'uncertain'};}
      finally{if(current===generation)busy=false;}
    }
    return {state,add,remove,reset,submit};
  }
  if(typeof module!=='undefined'&&module.exports)module.exports={createGroupDraft};else root.createGroupDraft=createGroupDraft;
})(globalThis);
