const assert=require('node:assert/strict');
const {createGroupDraft}=require('../msgflow-app/src/main/resources/static/assets/group-create.js');
(async()=>{
 let calls=[],uncertain=true;const group=createGroupDraft({makeId:()=> '22222222-2222-4222-8222-222222222222',send:async body=>{calls.push(JSON.stringify(body));if(uncertain){uncertain=false;throw new Error('connection lost');}return {conversationId:body.operationId};}});
 group.add({subjectId:'bob',displayName:'Bob'});group.add({subjectId:'carol',displayName:'Carol'});
 assert.equal((await group.submit('协作群')).kind,'uncertain');assert.equal((await group.submit('ignored')).kind,'created');assert.equal(calls[0],calls[1]);
 assert.equal(group.state().people.length,2);assert.throws(()=>group.add({subjectId:'bob',displayName:'Bob'}));
 let finish;const slow=createGroupDraft({makeId:()=> '33333333-3333-4333-8333-333333333333',send:()=>new Promise(resolve=>{finish=resolve;})});
 slow.add({subjectId:'bob',displayName:'Bob'});slow.add({subjectId:'carol',displayName:'Carol'});const request=slow.submit('群');slow.reset(true);finish({conversationId:'33333333-3333-4333-8333-333333333333'});
 assert.equal((await request).kind,'stale');assert.equal(slow.state().people.length,0);
 console.log('PASS: group creation retries the same request');
})().catch(e=>{console.error(e);process.exitCode=1});
