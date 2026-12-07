(function(root){
  'use strict';
  function valid(value){return typeof value==='string'&&value.trim().length>0&&value.length<=255&&!/[\u0000-\u001f\u007f]/.test(value);}
  function directPeer(value,self){
    if(!value||!valid(value.subjectId)||value.subjectId===self||!valid(value.displayName)||typeof value.enabled!=='boolean')return null;
    return {subjectId:value.subjectId,displayName:value.displayName,enabled:value.enabled};
  }
  function senderName(subject,self,peer,group){if(subject===self)return '我';const sender=group instanceof Map?group.get(subject):null;if(sender&&sender.subjectId===subject&&valid(sender.displayName)&&typeof sender.enabled==='boolean')return sender.displayName+(sender.enabled?'':'（已停用）');if(peer&&subject===peer.subjectId)return peer.displayName+(peer.enabled?'':'（已停用）');return subject;}
  if(typeof module==='object'&&module.exports)module.exports={directPeer,senderName};
  else {root.directPeer=directPeer;root.senderName=senderName;}
})(typeof globalThis!=='undefined'?globalThis:this);
