const {JSDOM}=require(process.env.MSGFLOW_JSDOM||'jsdom');
const fs=require('fs');
function runMobile(){
 const dom=new JSDOM(fs.readFileSync('docs/prototype/android/index.html','utf8'),{runScripts:'outside-only',url:'https://example.test/'}),d=dom.window.document,errors=[];
 dom.window.addEventListener('error',e=>errors.push(e.error||e.message));dom.window.eval(fs.readFileSync('docs/prototype/android/mobile.js','utf8')+'\n'+fs.readFileSync('docs/prototype/android/details.js','utf8'));
 const click=s=>{let x=d.querySelector(s);if(!x)throw Error('mobile missing '+s);x.click();if(errors.length)throw errors[0]}, val=(s,v)=>{d.querySelector(s).value=v}, ok=(x,m)=>{if(!x)throw Error('mobile '+m)};
 click('[data-page="mine"]');click('[data-action="detailScenarios"]');d.querySelector('#detailFail').click();click('[data-action="detailApply"]');click('[data-page="messages"]');click('[data-channel="项目协作"]');val('#messageInput','失败示例');click('[data-action="send"]');ok(d.querySelectorAll('.msg').length===4,'failed message count');click('[data-action="detailRetry"]');ok(d.querySelectorAll('.msg').length===4&&!d.querySelector('[data-action="detailRetry"]'),'retry creates no duplicate');
 click('[data-action="composeTools"]');click('[data-action="attachment"]');Object.defineProperty(d.querySelector('#detailFileInput'),'files',{value:[new dom.window.File(['x'],'示例.txt')]});val('#detailScan','扫描失败');click('[data-action="detailCheckFile"]');ok(d.querySelector('[data-action="detailSendFile"]').disabled,'failed scan blocks send');
 click('[data-action="back"]');Object.defineProperty(d.querySelector('#detailFileInput'),'files',{value:[new dom.window.File(['x'],'示例.txt')]});val('#detailScan','扫描通过');click('[data-action="detailCheckFile"]');click('[data-action="detailSendFile"]');ok(d.querySelector('.content').textContent.includes('示例.txt'),'attachment returns to chat');
 click('[data-action="context"]');click('[data-action="members"]');click('[data-action="detailRole"][data-member="0"]');ok(d.querySelectorAll('[data-action="detailRole"]').length===3&&d.querySelector('.content').textContent.includes('管理员'),'minimum administrators');
 dom.window.close();
}
function runDesktop(){
 const dom=new JSDOM(fs.readFileSync('docs/prototype/index.html','utf8'),{runScripts:'outside-only',url:'https://example.test/'}),d=dom.window.document,errors=[];
 dom.window.addEventListener('error',e=>errors.push(e.error||e.message));dom.window.eval(['prototype.js','flows.js','details.js'].map(x=>fs.readFileSync('docs/prototype/'+x,'utf8')).join('\n'));
 const click=s=>{let x=d.querySelector(s);if(!x)throw Error('desktop missing '+s);x.click();if(errors.length)throw errors[0]}, val=(s,v)=>{d.querySelector(s).value=v}, ok=(x,m)=>{if(!x)throw Error('desktop '+m)};
 click('[data-action="detailScenarios"]');d.querySelector('#failNext').click();click('[data-action="detailApply"]');click('[data-channel="项目协作"]');val('#messageInput','失败示例');click('[data-action="send"]');ok(d.querySelectorAll('.message').length===4,'failed message count');click('[data-action="detailRetry"]');ok(d.querySelectorAll('.message').length===4&&!d.querySelector('[data-action="detailRetry"]'),'retry creates no duplicate');
 click('[data-action="attach"]');Object.defineProperty(d.querySelector('#detailFileInput'),'files',{value:[new dom.window.File(['x'],'示例.txt')]});val('#detailScan','扫描不可用');click('[data-action="detailCheckFile"]');ok(d.querySelector('[data-action="detailSendFile"]').disabled,'unavailable scan blocks send');click('#closeModal');
 click('[data-channel="测试反馈"]');click('[data-action="save"][data-index="0"]');click('[data-page="home"]');click('[data-action="detailScenarios"]');d.querySelector('#revoked').click();click('[data-action="detailApply"]');click('[data-page="saved"]');ok(!d.querySelector('#view').textContent.includes('测试问题请'),'revoked saved content');click('[data-channel="测试反馈"]');ok(d.querySelector('#modalTitle').textContent==='无法访问','revoked conversation');
 dom.window.close();
}
runDesktop();runMobile();console.log('PASS details: failed message retry, member minimum and revoked access');
