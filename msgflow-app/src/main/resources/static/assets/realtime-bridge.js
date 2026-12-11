(function(root,factory){if(typeof module==='object'&&module.exports)module.exports=factory();else root.createRealtimeBridge=factory().createRealtimeBridge;})(typeof globalThis==='object'?globalThis:this,function(){
  'use strict';
  function createRealtimeBridge({capability,load,credential,onRefresh=()=>{},onAuthFailure=()=>{},schedule=(fn,ms)=>setTimeout(fn,ms),cancel=clearTimeout,now=()=>Date.now()}){
    let active=false,enabled=false,version=0,connectionEpoch=0,retryEpoch=0,hintEpoch=0,adapter=null,timer=null,hintTimer=null,lastRefresh=-Infinity;
    function cancelRetry(){retryEpoch++;if(timer!==null){cancel(timer);timer=null;}}
    function cancelHint(){hintEpoch++;if(hintTimer!==null){cancel(hintTimer);hintTimer=null;}}
    function refreshHint(live){
      if(!live())return;
      const time=now(),elapsed=time-lastRefresh;
      if(elapsed>=1000||elapsed<0){cancelHint();lastRefresh=time;onRefresh();return;}
      if(hintTimer!==null)return;
      const ticket=++hintEpoch;
      hintTimer=schedule(()=>{if(ticket!==hintEpoch)return;hintTimer=null;hintEpoch++;if(!live())return;lastRefresh=now();try{onRefresh();}catch(_){}},1000-elapsed);
    }
    function retry(current){
      if(!active||current!==version||timer!==null)return;
      const ticket=++retryEpoch;
      timer=schedule(()=>{if(ticket!==retryEpoch)return;timer=null;retryEpoch++;if(active&&current===version)void reconnect(current);},30000);
    }
    async function reconnect(current){
      const old=adapter;adapter=null;connectionEpoch++;cancelHint();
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
            catch(error){if(error?.login&&live()){active=false;version++;cancelRetry();cancelHint();onAuthFailure(error);}throw error;}
          },
          onRefresh:()=>refreshHint(live),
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
      active=false;version++;connectionEpoch++;cancelRetry();cancelHint();
      const old=adapter;adapter=null;if(old)try{await old.stop();}catch(_){}
    }
    return {start,stop};
  }
  return {createRealtimeBridge};
});
