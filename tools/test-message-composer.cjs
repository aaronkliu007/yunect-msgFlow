const {test}=require('node:test');
const assert=require('node:assert/strict');
const {createMessageComposer}=require('../msgflow-app/src/main/resources/static/assets/message-composer.js');

test('an unresponsive send times out and retries the same message and reply',async()=>{
  const requests=[];let signal;
  const composer=createMessageComposer({timeoutMs:10,makeId:()=> 'id',send:(request,abortSignal)=>{requests.push(request);if(requests.length===1){signal=abortSignal;return new Promise(()=>{});}return Promise.resolve();}});
  assert.equal((await composer.send('room','answer','m1')).kind,'uncertain');
  assert.equal(signal.aborted,true);assert.equal(composer.busy(),false);
  assert.equal((await composer.send('room','answer','m1')).kind,'sent');
  assert.deepEqual(requests,[{conversation:'room',content:'answer',messageId:'id',replyTo:'m1'},{conversation:'room',content:'answer',messageId:'id',replyTo:'m1'}]);
});

test('uncertain sends retain their original content and identifier for retry',async()=>{
  let ids=0,requests=[];
  const composer=createMessageComposer({makeId:()=>`id-${++ids}`,send:async request=>{requests.push(request);if(requests.length===1)throw new Error('lost response');}});
  assert.equal((await composer.send('room','hello')).kind,'uncertain');
  assert.equal(composer.pending().content,'hello');
  assert.equal((await composer.send('room','changed')).kind,'locked');
  assert.equal((await composer.send('room','hello')).kind,'sent');
  assert.deepEqual(requests,[{conversation:'room',content:'hello',messageId:'id-1'},{conversation:'room',content:'hello',messageId:'id-1'}]);
  assert.equal(composer.pending(),null);
});

test('in-flight send cannot be discarded and stale responses cannot change a reset composer',async()=>{
  let finish;const composer=createMessageComposer({makeId:()=> 'id',send:()=>new Promise(resolve=>{finish=resolve;})});
  const result=composer.send('room','hello');assert.equal(composer.busy(),true);assert.equal(composer.discard(),false);
  composer.reset();finish();assert.equal((await result).kind,'stale');assert.equal(composer.pending(),null);
});
test('saves a content-free locator before sending and clears it only after success',async()=>{
  const events=[];let calls=0;
  const composer=createMessageComposer({makeId:()=> 'id',onPending:item=>events.push(['pending',item]),onSent:item=>events.push(['sent',item]),
    send:async()=>{events.push(['request']);if(++calls===1)throw new Error('unknown');}});
  assert.equal((await composer.send('room','private')).kind,'uncertain');assert.deepEqual(events,[['pending',{conversation:'room',messageId:'id'}],['request']]);
  assert.equal((await composer.send('room','private')).kind,'sent');assert.deepEqual(events.at(-1),['sent',{conversation:'room',messageId:'id'}]);
});

test('reply target stays fixed across an uncertain send and retry',async()=>{
 const calls=[];let n=0;const composer=createMessageComposer({makeId:()=> 'id',send:async r=>{calls.push(r);if(!n++)throw Error('lost')}});
 assert.equal((await composer.send('room','answer','m1')).kind,'uncertain');assert.equal((await composer.send('room','answer','m2')).kind,'locked');assert.equal((await composer.send('room','answer','m1')).kind,'sent');assert.deepEqual(calls.map(x=>x.replyTo),['m1','m1']);
});
test('an uncertain mention send keeps the same selected recipients on retry',async()=>{
 const calls=[];let n=0;const c=createMessageComposer({makeId:()=> 'id',send:async r=>{calls.push(r);if(!n++)throw Error('lost');}});
 assert.equal((await c.send('room','hello',null,['bob','charlie'])).kind,'uncertain');
 assert.equal((await c.send('room','hello',null,['bob'])).kind,'locked');
 assert.equal((await c.send('room','hello',null,['bob','charlie'])).kind,'sent');
 assert.deepEqual(calls.map(x=>x.recipients),[['bob','charlie'],['bob','charlie']]);
});
