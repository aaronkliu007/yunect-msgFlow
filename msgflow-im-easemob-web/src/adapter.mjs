/** 环信回调只触发刷新提示；业务内容和权限始终由 msgFlow 接口确认。 */
export function createEasemobRefresh({sdk,getCredential,onRefresh=()=>{},onState=()=>{},schedule=(fn,ms)=>setTimeout(fn,ms),cancel=clearTimeout}) {
  if(!sdk?.ChatClient?.init||!sdk.ChatManager||typeof getCredential!=='function')throw new TypeError('Invalid IM adapter configuration');
  let client=null,identity=null,version=0,timer=null,opening=false,stopping=false,renewing=false;
  const handler='msgflow-refresh-v1';
  const valid=value=>typeof value==='string'&&value.trim().length>0&&value.length<=16384&&!/[\u0000-\u001f\u007f]/.test(value);
  const credentials=value=>value&&valid(value.appKey)&&value.appKey.length<=255&&valid(value.userId)&&value.userId.length<=255&&valid(value.token);
  function state(value){try{onState(value)}catch(_){/* 不将 UI 异常传播给 SDK */}}
  function hint(current){
    if(current!==version||!client||timer!==null)return;
    timer=schedule(()=>{timer=null;if(current!==version||!client)return;try{onRefresh()}catch(_){/* 下次定时同步仍可恢复 */}},250);
  }
  async function stop(){
    if(stopping)return;stopping=true;version++;if(timer!==null){cancel(timer);timer=null;}
    const old=client;client=null;identity=null;
    let failed=false;
    try{if(old){
      try{old.chatManager.removeEventHandler(handler)}catch(_){failed=true;}
      try{old.removeEventHandler(handler)}catch(_){failed=true;}
      try{await old.logout()}catch(_){failed=true;}
    }}
    finally{stopping=false;state(failed?'unavailable':'disconnected');}
    if(failed)throw new Error('IM disconnect unavailable');
  }
  async function start(){
    if(client||opening||stopping)throw new Error('IM adapter already active');
    opening=true;const current=++version;
    try{
      const credential=await getCredential();if(current!==version)return;if(!credentials(credential))throw new Error('IM credential unavailable');
      identity={appKey:credential.appKey,userId:credential.userId};
      const active=sdk.ChatClient.init({appKey:credential.appKey,managers:[sdk.ChatManager]});client=active;
      active.chatManager.addEventHandler(handler,{onMessage:message=>{if(message?.type==='cmd'&&message.body?.action==='msgflow.refresh.v1')hint(current);}});
      active.addEventHandler(handler,{
        onConnected:()=>{if(current===version){state('connected');hint(current);}},
        onDisconnected:()=>{if(current===version)state('disconnected');},
        onReconnectFailed:()=>{if(current===version)state('unavailable');},
        onTokenExpired:()=>{if(current===version)state('unavailable');},
        onTokenWillExpire:async()=>{
          if(current!==version||renewing)return;renewing=true;
          try{const next=await getCredential();if(current!==version)return;
            if(!credentials(next)||next.appKey!==identity.appKey||next.userId!==identity.userId)throw new Error('IM credential mismatch');
            await active.renewToken(next.token);
          }catch(_){if(current===version){try{await stop()}catch(_){}state('unavailable');}}
          finally{renewing=false;}
        }
      });
      await active.login({userId:credential.userId,token:credential.token});
      if(current!==version){await active.logout();return;}
    }catch(_){if(current===version){try{await stop()}catch(_){}state('unavailable');}throw new Error('IM connection unavailable');}
    finally{opening=false;}
  }
  return {start,stop};
}
