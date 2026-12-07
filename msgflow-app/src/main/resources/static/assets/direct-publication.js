(function(root,factory){if(typeof module==='object'&&module.exports)module.exports=factory();else root.createDirectPublication=factory().createDirectPublication;})(typeof globalThis==='object'?globalThis:this,()=>{
  'use strict';
  function createDirectPublication({send,onChange=()=>{}}){
    let phase='idle',pending=null,generation=0;
    function update(next){phase=next;onChange({phase});}
    async function run(){if(!pending||phase==='sending'||phase==='sent')return;const value=pending,seq=generation;update('sending');
      try{await send(value.key,value.request);if(seq!==generation)return;pending=null;update('sent');}
      catch(_){if(seq!==generation)return;update('uncertain');}}
    function start(input){if(phase!=='idle')return Promise.resolve();if(!input||!['key','tenant','project','grantId','secret','workItemId'].every(k=>typeof input[k]==='string'&&input[k]))throw new Error('Invalid publication');
      pending={key:input.key,request:{tenant:input.tenant,project:input.project,publication:{grantId:input.grantId,secret:input.secret,workItemId:input.workItemId}}};return run();}
    function reset(){generation++;pending=null;update('idle');}
    return {start,retry:run,reset,state:()=>({phase})};
  }
  return {createDirectPublication};
});
