const {test}=require('node:test');
const assert=require('node:assert/strict');
const {createContactSearch}=require('../msgflow-app/src/main/resources/static/assets/contact-search.js');
test('searches bounded pages and opens only a current result',async()=>{
  const calls=[],opened=[];let last;
  const search=createContactSearch({load:async(q,c)=>{calls.push([q,c]);return c===null?{items:[{subjectId:'bob',displayName:'<小王>',organization:'研发'}],nextCursor:'next'}:{items:[{subjectId:'carol',displayName:'小李',organization:''}],nextCursor:null}},
    open:async id=>({conversationId:'room-'+id}),onChange:s=>last=s,onOpened:id=>opened.push(id)});
  await search.start('研发');assert.equal(last.items[0].displayName,'<小王>');await search.next();
  assert.deepEqual(calls,[['研发',null],['研发','next']]);assert.equal(last.items.length,2);
  await search.open('carol');assert.deepEqual(opened,['room-carol']);
  await assert.rejects(()=>search.open('unlisted'));search.reset();assert.equal(last.items.length,0);
});
test('invalidates late results and clears previously shown employees on failure',async()=>{
  let resolve,last;const search=createContactSearch({load:()=>new Promise(done=>resolve=done),open:async()=>{},onChange:s=>last=s,onOpened:()=>{}});
  const pending=search.start('王');search.reset();resolve({items:[{subjectId:'old',displayName:'过期',organization:''}],nextCursor:null});await pending;
  assert.equal(last.items.length,0);assert.equal(last.phase,'idle');
  const broken=createContactSearch({load:async()=>{throw new Error('offline')},open:async()=>{},onChange:s=>last=s,onOpened:()=>{}});
  await broken.start('王');assert.equal(last.phase,'error');assert.equal(last.items.length,0);
});
