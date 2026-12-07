const {test}=require('node:test');
const assert=require('node:assert/strict');
const {createConversationList}=require('../msgflow-app/src/main/resources/static/assets/conversation-list.js');

test('refresh revalidates every loaded page and preserves pagination',async()=>{
  let data=Array.from({length:105},(_,i)=>`id${String(i).padStart(3,'0')}`),view;
  const list=createConversationList({load:async after=>data.slice(after===null?0:data.indexOf(after)+1,after===null?50:data.indexOf(after)+51),onChange:value=>{view=value;}});
  await list.refresh();await list.more();assert.equal(view.items.length,100);assert.equal(view.hasMore,true);
  data=['id-new',...data.filter(id=>id!=='id001')];await list.refresh();
  assert.equal(view.items.length,100);assert.equal(view.items[0],'id-new');assert.equal(view.items.includes('id001'),false);assert.equal(view.hasMore,true);
  await list.more();assert.equal(view.items.length,105);assert.equal(view.hasMore,false);
});
test('refresh requested during pagination is applied after it completes',async()=>{
  let resolve,view,calls=0;
  const list=createConversationList({load:async after=>{calls++;if(calls===1)return Array.from({length:50},(_,i)=>`a${i}`);if(calls===2)return await new Promise(done=>{resolve=done});return [];},onChange:value=>{view=value;}});
  await list.refresh();const next=list.more();await list.refresh();resolve(['last']);await next;await new Promise(done=>setImmediate(done));
  assert.equal(calls,3);assert.deepEqual(view.items,[]);
});
test('reset invalidates late data and late errors from the previous login',async()=>{
  let resolve,reject,views=0,errors=0;
  const list=createConversationList({load:()=>new Promise((yes,no)=>{resolve=yes;reject=no;}),onChange:()=>views++,onError:()=>errors++});
  const old=list.refresh();list.reset();resolve(['private']);await old;assert.equal(views,0);
  const next=list.refresh();list.reset();reject(new Error('old login'));await next;assert.equal(errors,0);
});
test('invalid or duplicated server pages never replace the last good list',async()=>{
  let response=['good'],view,errors=0;
  const list=createConversationList({load:async()=>response,onChange:value=>{view=value;},onError:()=>errors++});
  await list.refresh();response=['bad','bad'];await list.refresh();assert.deepEqual(view.items,['good']);assert.equal(errors,1);
});

test('recent pages use activity and id as the cursor while keeping ids for display',async()=>{
 const rows=Array.from({length:51},(_,i)=>({conversationId:`id${i}`,activityAt:'2026-01-02T00:00:00Z'}));let cursor,view;
 const list=createConversationList({load:async after=>{cursor=after;return after===null?rows.slice(0,50):rows.slice(50)},idOf:x=>x.conversationId,cursorOf:x=>x,onChange:value=>view=value});
 await list.refresh();await list.more();assert.deepEqual(cursor,rows[49]);assert.equal(view.items[50],'id50');
});
