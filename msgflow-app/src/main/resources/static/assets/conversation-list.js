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
        let result,cursor,count,targetPages=Math.max(1,pages)+(append?1:0);
        for(let attempt=0;attempt<2;attempt++){
          const seen=new Set(),segments=[];result=[];cursor=null;count=0;
          for(let i=0;i<targetPages;i++){
            const requested=cursor,page=await load(cursor);if(current!==version)return;valid(page,seen);const ids=page.map(idOf);result.push(...ids);count++;
            cursor=page.length===50?cursorOf(page[page.length-1]):null;segments.push({requested,ids,boundary:JSON.stringify(cursor)});if(cursor===null)break;
          }
          let changed=false;if(attempt===0&&!pending){for(const segment of segments.slice(0,-1)){const page=await load(segment.requested);if(current!==version)return;valid(page,new Set());const ids=page.map(idOf),boundary=page.length===50?cursorOf(page[page.length-1]):null;if(ids.length!==segment.ids.length||ids.some((id,index)=>segment.ids[index]!==id)||JSON.stringify(boundary)!==segment.boundary){changed=true;break;}if(pending)break;}}
          if(changed&&!pending)continue;
          break;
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
