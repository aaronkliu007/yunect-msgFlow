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
 const rows=Array.from({length:51},(_,i)=>({conversationId:`id${i}`,activityAt:'2026-01-02T00:00:00Z'}));let cursors=[],view;
 const list=createConversationList({load:async after=>{cursors.push(after);return after===null?rows.slice(0,50):rows.slice(50)},idOf:x=>x.conversationId,cursorOf:x=>x,onChange:value=>view=value});
 await list.refresh();await list.more();assert.deepEqual(cursors[2],rows[49]);assert.equal(view.items[50],'id50');
});

test('refresh retains a conversation that moves to the first page between page requests',async()=>{
 let data=Array.from({length:100},(_,i)=>`id${String(i).padStart(3,'0')}`),view,move=false;
 const list=createConversationList({load:async after=>{const start=after===null?0:data.indexOf(after)+1;const page=data.slice(start,start+50);if(move&&after===null){move=false;data=['id075',...data.filter(id=>id!=='id075')];}return page;},onChange:value=>view=value});
 await list.refresh();await list.more();move=true;await list.refresh();
 assert.equal(view.items.includes('id075'),true);assert.equal(view.items[0],'id075');assert.equal(new Set(view.items).size,view.items.length);
});

test('continuous activity performs at most one additional refresh',async()=>{
 let data=Array.from({length:100},(_,i)=>`id${String(i).padStart(3,'0')}`),churn=false,calls=0,changes=0;
 const list=createConversationList({load:async after=>{calls++;const start=after===null?0:data.indexOf(after)+1;const page=data.slice(start,start+50);if(churn&&after===null){const id=data[75];data=[id,...data.filter(x=>x!==id)];}return page;},onChange:()=>changes++});
 await list.refresh();await list.more();calls=0;changes=0;churn=true;await list.refresh();assert.equal(calls,5);assert.equal(changes,1);
});

test('refresh detects movement from a later page to a middle page',async()=>{
 let data=Array.from({length:150},(_,i)=>`id${String(i).padStart(3,'0')}`),view,move=false;
 const list=createConversationList({load:async after=>{const start=after===null?0:data.indexOf(after)+1;const page=data.slice(start,start+50);if(move&&after==='id049'){move=false;data=data.filter(id=>id!=='id125');data.splice(60,0,'id125');}return page;},onChange:value=>view=value});
 await list.refresh();await list.more();await list.more();move=true;await list.refresh();assert.equal(view.items.includes('id125'),true);assert.equal(new Set(view.items).size,view.items.length);
});

test('refresh detects a changed page boundary even when the first page ids are unchanged',async()=>{
 let rows=Array.from({length:100},(_,i)=>({id:`id${String(i).padStart(3,'0')}`,activity:1000-i*10})),move=false,view;
 const list=createConversationList({load:async after=>{const ordered=[...rows].sort((a,b)=>b.activity-a.activity||a.id.localeCompare(b.id));const page=ordered.filter(x=>!after||x.activity<after.activity||x.activity===after.activity&&x.id>after.id).slice(0,50).map(x=>({...x}));if(move&&after===null){move=false;rows=rows.map(x=>x.id==='id049'?{...x,activity:515}:x.id==='id050'?{...x,activity:512}:x);}return page;},idOf:x=>x.id,cursorOf:x=>x,onChange:value=>view=value});
 await list.refresh();await list.more();move=true;await list.refresh();assert.equal(view.items.includes('id050'),true);
});
