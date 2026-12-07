(function(root){
  'use strict';
  function matches(input,result){return !!result&&result.subjectId===input.subjectId&&result.displayName===input.displayName&&result.organization===input.organization&&result.enabled===input.enabled&&result.version===input.version+1;}
  async function saveEmployee(input,save,read){
    try{const result=await save(input);if(!matches(input,result))throw new Error('invalid receipt');return {kind:'saved',employee:result};}
    catch(error){
      if(error.login)throw error;
      if(error.status===400||error.status===403)return {kind:'denied'};
      try{const current=await read(input.subjectId);return matches(input,current)?{kind:'saved',employee:current}:{kind:'conflict'};}
      catch(lookup){if(lookup.login)throw lookup;if(lookup.status===404)return {kind:'uncertain'};return {kind:'uncertain'};}
    }
  }
  if(typeof module!=='undefined'&&module.exports)module.exports={saveEmployee};else root.saveEmployee=saveEmployee;
})(globalThis);
