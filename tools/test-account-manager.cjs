const assert=require('node:assert/strict');
const {createAccountManager}=require('../msgflow-app/src/main/resources/static/assets/account-manager.js');
(async()=>{
 let stored=null, lost=false;
 const manager=createAccountManager({find:async()=>{if(!stored)throw Object.assign(new Error(),{status:404});return stored;},
   create:async input=>{stored={loginName:input.loginName,subjectId:input.subjectId,enabled:true,version:0};if(lost)throw new Error('network');},
   changeStatus:async input=>{if(input.version!==stored.version)throw Object.assign(new Error(),{status:409});stored={...stored,enabled:input.enabled,version:stored.version+1};},
   changePassword:async()=>{}});
 assert.equal((await manager.find('bob')).kind,'missing');
 lost=true;const uncertain=await manager.create({subjectId:'bob',loginName:'bob-login',password:'long-password'});
 assert.equal(uncertain.kind,'uncertain');assert.equal(uncertain.account.loginName,'bob-login');
 assert.equal((await manager.find('bob')).kind,'found');
 assert.equal((await manager.setEnabled(stored,false)).kind,'saved');
 assert.equal((await manager.setEnabled({...stored,version:0},true)).kind,'conflict');
 const expired=createAccountManager({find:async()=>{throw Object.assign(new Error(),{login:true});},create:async()=>{},changeStatus:async()=>{},changePassword:async()=>{}});
 assert.equal((await expired.resetPassword(stored,'new-password-123')).kind,'login');
 console.log('account management states passed');
})().catch(error=>{console.error(error);process.exitCode=1});
