(function(root){
  'use strict';
  function createAccountManager({find,create,changeStatus,changePassword}) {
    const valid=a=>a&&typeof a.subjectId==='string'&&a.subjectId.length>0&&typeof a.loginName==='string'&&a.loginName.length>0&&typeof a.enabled==='boolean'&&Number.isSafeInteger(a.version)&&a.version>=0;
    async function lookup(subjectId){try{const account=await find(subjectId);if(!valid(account)||account.subjectId!==subjectId)throw new Error('invalid account');return {kind:'found',account};}catch(error){if(error.status===404)return {kind:'missing'};if(error.login)return {kind:'login',error};if(error.status===403)return {kind:'denied'};return {kind:'error'};}}
    async function reconcile(subjectId,kind){const current=await lookup(subjectId);if(current.kind==='login')return current;return {kind,account:current.kind==='found'?current.account:null};}
    async function perform(action,subjectId){try{await action();return reconcile(subjectId,'saved');}catch(error){if(error.login)return {kind:'login',error};if(error.status===409)return reconcile(subjectId,'conflict');if(error.status===400||error.status===403)return {kind:'denied'};return reconcile(subjectId,'uncertain');}}
    return {find:lookup,create:input=>perform(()=>create(input),input.subjectId),setEnabled:(account,enabled)=>perform(()=>changeStatus({loginName:account.loginName,version:account.version,enabled}),account.subjectId),resetPassword:(account,password)=>perform(()=>changePassword({loginName:account.loginName,version:account.version,password}),account.subjectId)};
  }
  if(typeof module!=='undefined'&&module.exports)module.exports={createAccountManager};else root.createAccountManager=createAccountManager;
})(globalThis);
