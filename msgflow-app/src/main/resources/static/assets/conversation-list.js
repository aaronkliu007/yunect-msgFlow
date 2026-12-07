(function(root,factory){if(typeof module==='object'&&module.exports)module.exports=factory();else root.createConversationList=factory().createConversationList;})(typeof globalThis==='object'?globalThis:this,function(){
  'use strict';
  function createConversationList({load,onChange=()=>{},onError=()=>{},idOf=x=>x,cursorOf=x=>x}){
    let items=[],after=null,pages=0,version=0,busy=false,pending=false;
    function valid(page,seen){
      if(!Array.isArray(page)||page.length>50)throw new Error('Invalid conversation page');
      for(const item of page){const id=idOf(item);if(typeof id!=='string'||!id.trim()||id.length>255||/[\u0000-\u001f\u007f]/.test(id)||seen.has(id))throw new Error('Invalid conversation page');seen.add(id);}
    }
    async function run(append){
      if(busy){if(!append)pending=true;return;}
      if(append&&!after)return;
      busy=true;const current=version;
      try{
        const result=append?[...items]:[],seen=new Set(result);let cursor=append?after:null,count=append?pages:0;
        const limit=append?1:Math.max(1,pages);
        for(let i=0;i<limit;i++){
          const page=await load(cursor);if(current!==version)return;valid(page,seen);result.push(...page.map(idOf));count++;
          cursor=page.length===50?cursorOf(page[page.length-1]):null;if(cursor===null)break;
        }
        items=result;after=cursor;pages=count;onChange({items:[...items],hasMore:after!==null});
      }catch(error){if(current===version)onError(error);}
      finally{if(current===version){busy=false;if(pending){pending=false;void run(false);}}}
    }
    function reset(){version++;busy=false;pending=false;items=[];after=null;pages=0;}
    return {refresh:()=>run(false),more:()=>run(true),reset};
  }
  return {createConversationList};
});
