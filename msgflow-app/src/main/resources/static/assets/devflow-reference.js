(function(root){
  'use strict';
  const uuid=/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
  function reference(origin,kind,tenant,project,id){
    if(!['work-item','requirement','test-case'].includes(kind)||![tenant,project].every(x=>typeof x==='string'&&x.length>0&&x.length<=128&&x===x.trim()&&!/[\u0000-\u001f\u007f]/.test(x))||!uuid.test(id))throw new Error('invalid reference');
    return origin+'/#/'+kind+'?'+new URLSearchParams({tenant,project,id});
  }
  function safeReference(line,origin){
    if(!origin)return false;
    try{const url=new URL(line),match=/^#\/(work-item|requirement|test-case)\?/.exec(url.hash);if(url.origin!==origin||url.pathname!=='/'||url.search||!match)return false;
      const params=new URLSearchParams(url.hash.slice(match[0].length));if([...params.keys()].some(k=>!['tenant','project','id'].includes(k))||['tenant','project','id'].some(k=>params.getAll(k).length!==1))return false;
      return reference(origin,match[1],params.get('tenant'),params.get('project'),params.get('id'))===line;
    }catch(_){return false;}
  }
  function referenceLabel(line,origin){
    if(!safeReference(line,origin))return null;
    const kind=new URL(line).hash.slice(2).split('?')[0];
    return {'work-item':'工作项','requirement':'需求','test-case':'测试用例'}[kind]||null;
  }
  if(typeof module!=='undefined'&&module.exports)module.exports={reference,safeReference,referenceLabel};else{root.devflowReference=reference;root.isSafeDevflowReference=safeReference;root.devflowReferenceLabel=referenceLabel;}
})(globalThis);
