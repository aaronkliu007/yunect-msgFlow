(function(root){
  'use strict';
  /** 消息列表由新到旧排列；草稿按界面所见的时间顺序整理。 */
  function orderedMessageSelection(items, selected) {
    if(!Array.isArray(items)||!(selected instanceof Set))throw new Error('Invalid selection');
    const result=[];
    for(let index=items.length-1;index>=0;index--){const id=items[index]?.messageId;if(selected.has(id))result.push(id);}
    if(result.length!==selected.size||new Set(result).size!==result.length)throw new Error('Selection no longer available');
    return result;
  }
  if(typeof module!=='undefined'&&module.exports)module.exports={orderedMessageSelection};else root.orderedMessageSelection=orderedMessageSelection;
})(globalThis);
