(function (root) {
  'use strict';
  function cardPresentation(value) {
    if (!value || typeof value.restricted !== 'boolean') throw new Error('invalid card');
    if (value.restricted) return {kind:'restricted'};
    if (typeof value.title !== 'string' || !value.title.trim() || value.title.length > 255 || !['TASK','DEFECT'].includes(value.type)) throw new Error('invalid card');
    const url = new URL(value.url);
    const local = ['localhost','127.0.0.1','[::1]'].includes(url.hostname);
    if (url.username || url.password || url.search || url.pathname !== '/' || !(url.protocol === 'https:' || local && url.protocol === 'http:') || !url.hash.startsWith('#/work-item?')) throw new Error('invalid destination');
    const params = new URLSearchParams(url.hash.slice('#/work-item?'.length));
    if ([...params.keys()].some(key => !['tenant','project','id'].includes(key)) || ['tenant','project','id'].some(key => params.getAll(key).length !== 1) || !params.get('tenant') || !params.get('project') || !/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(params.get('id'))) throw new Error('invalid destination');
    return {kind:'available',title:value.title,type:value.type,url:url.href};
  }
  function createCardVerifier({request,show,stale,onLogin=()=>{}}) {
    let generation=0;
    const verify=async()=>{
      const current=++generation;show({kind:'loading'});
      try {const value=cardPresentation(await request());if(current===generation&&!stale())show(value);}
      catch(error){if(current!==generation||stale())return;if(error.login)onLogin(error);else show({kind:error.status===404?'missing':'unavailable'});}
    };
    verify.hide=()=>{generation++;show({kind:'loading'});};
    return verify;
  }
  if (typeof module !== 'undefined' && module.exports) module.exports = {cardPresentation,createCardVerifier};
  else {root.cardPresentation = cardPresentation;root.createCardVerifier=createCardVerifier;}
})(globalThis);
