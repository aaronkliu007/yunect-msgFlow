(function(root){
  'use strict';
  function createContactSearch({load,open,onChange,onOpened,onLogin=()=>{}}) {
    let generation=0,query='',cursor=null,items=[],phase='idle',visited=new Set();
    function publish(){onChange({phase,items:[...items],hasMore:cursor!==null,query});}
    function reset(){generation++;query='';cursor=null;items=[];visited=new Set();phase='idle';publish();}
    function valid(value,max){return typeof value==='string'&&value.trim().length>0&&value.length<=max&&!/[\u0000-\u001f\u007f]/.test(value);}
    async function page(next){
      const current=generation,requested=next?cursor:null;if(phase==='loading'||phase==='opening'||next&&requested===null)return;
      phase='loading';publish();
      try{
        const page=await load(query,requested);if(current!==generation)return;
        if(!page||!Array.isArray(page.items)||page.items.length>20||!(page.nextCursor===null||valid(page.nextCursor,512))||page.nextCursor!==null&&(page.nextCursor===requested||visited.has(page.nextCursor)))throw new Error('invalid directory');
        const nextItems=next?[...items]:[],seen=new Set(nextItems.map(item=>item.subjectId));
        for(const item of page.items){
          if(!item||!valid(item.subjectId,255)||!valid(item.displayName,255)||typeof item.organization!=='string'||item.organization.length>255||/[\u0000-\u001f\u007f]/.test(item.organization)||seen.has(item.subjectId))throw new Error('invalid directory');
          seen.add(item.subjectId);nextItems.push({subjectId:item.subjectId,displayName:item.displayName,organization:item.organization});
        }
        if(requested!==null)visited.add(requested);items=nextItems;cursor=page.nextCursor;phase='ready';publish();
      }catch(error){if(current!==generation)return;items=[];cursor=null;phase='error';publish();if(error.login)onLogin(error);}
    }
    async function start(value){
      if(!valid(value,128))throw new Error('invalid search');generation++;query=value.trim();cursor=null;items=[];visited=new Set();phase='idle';await page(false);
    }
    async function openContact(id){
      if(phase!=='ready'||!items.some(item=>item.subjectId===id))throw new Error('invalid contact');
      const current=generation;phase='opening';publish();
      try{const result=await open(id);if(current!==generation)return;if(!result||!valid(result.conversationId,128))throw new Error('invalid conversation');phase='ready';publish();onOpened(result.conversationId);}
      catch(error){if(current!==generation)return;items=[];cursor=null;phase='error';publish();if(error.login)onLogin(error);}
    }
    reset();return {start,next:()=>page(true),open:openContact,reset};
  }
  if(typeof module!=='undefined'&&module.exports)module.exports={createContactSearch};else root.createContactSearch=createContactSearch;
})(globalThis);
