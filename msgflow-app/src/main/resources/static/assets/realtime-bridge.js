(function(root,factory){if(typeof module==='object'&&module.exports)module.exports=factory();else root.createRealtimeBridge=factory().createRealtimeBridge;})(typeof globalThis==='object'?globalThis:this,function(){
  'use strict';
  function createRealtimeBridge({capability,load,credential,onRefresh=()=>{},onAuthFailure=()=>{},schedule=(fn,ms)=>setTimeout(fn,ms),cancel=clearTimeout,now=()=>Date.now()}){
    let active=false,enabled=false,version=0,connectionEpoch=0,retryEpoch=0,adapter=null,timer=null,lastRefresh=-Infinity;
    function cancelRetry(){retryEpoch++;if(timer!==null){cancel(timer);timer=null;}}
    function retry(current){
      if(!active||current!==version||timer!==null)return;
      const ticket=++retryEpoch;
      timer=schedule(()=>{if(ticket!==retryEpoch)return;timer=null;retryEpoch++;if(active&&current===version)void reconnect(current);},30000);
    }
    async function reconnect(current){
      const old=adapter;adapter=null;connectionEpoch++;
      if(old)try{await old.stop();}catch(_){}
      if(active&&current===version)await (enabled?connect(current):probe(current));
    }
    async function connect(current){
      const epoch=++connectionEpoch;
      const live=()=>active&&current===version&&epoch===connectionEpoch;
      try{
        const module=await load();if(!live())return;
        if(typeof module?.createEasemobRefreshAdapter!=='function')throw new Error('adapter unavailable');
        const instance=module.createEasemobRefreshAdapter({
          getCredential:async()=>{
            try{return await credential();}
            catch(error){if(error?.login&&live()){active=false;version++;cancelRetry();onAuthFailure(error);}throw error;}
          },
          onRefresh:()=>{const time=now();if(live()&&(time-lastRefresh>=3000||time<lastRefresh)){lastRefresh=time;onRefresh();}},
          onState:value=>{if(!live())return;if(value==='unavailable'||value==='disconnected')retry(current);else if(value==='connected')cancelRetry();}
        });
        adapter=instance;await instance.start();
        if(!live()){if(adapter===instance)adapter=null;try{await instance.stop();}catch(_){};}
      }catch(_){if(live())retry(current);}
    }
    async function probe(current){
      try{const available=await capability();if(!active||current!==version)return;enabled=available===true;if(!enabled){active=false;return;}await connect(current);}
      catch(error){if(error?.login&&active&&current===version){active=false;version++;onAuthFailure(error);}else retry(current);}
    }
    async function start(){
      if(active)return;active=true;enabled=false;lastRefresh=-Infinity;const current=++version;await probe(current);
    }
    async function stop(){
      active=false;version++;connectionEpoch++;cancelRetry();
      const old=adapter;adapter=null;if(old)try{await old.stop();}catch(_){}
    }
    return {start,stop};
  }
  return {createRealtimeBridge};
});
