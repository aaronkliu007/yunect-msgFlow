const {test}=require('node:test');const assert=require('node:assert/strict');
const {directPeer,senderName}=require('../msgflow-app/src/main/resources/static/assets/message-names.js');
test('uses current user and exact authorized direct peer identities',()=>{
  const peer=directPeer({subjectId:'bob',displayName:'小李',enabled:true},'alice');
  assert.equal(senderName('alice','alice',peer),'我');assert.equal(senderName('bob','alice',peer),'小李');
  assert.equal(senderName('other','alice',peer),'other');
  assert.equal(senderName('bob','alice',directPeer({subjectId:'bob',displayName:'小李',enabled:false},'alice')),'小李（已停用）');
});
test('rejects malformed or self-referencing directory data and falls back safely',()=>{
  assert.equal(directPeer({subjectId:'alice',displayName:'Alice',enabled:true},'alice'),null);
  assert.equal(directPeer({subjectId:'bob',displayName:'x\n',enabled:true},'alice'),null);
  assert.equal(senderName('bob','alice',null),'bob');
});

test('uses visible group sender names and indicates disabled employees',()=>{
  const group=new Map([['bob',{subjectId:'bob',displayName:'小波',enabled:false}]]);
  assert.equal(senderName('bob','alice',null,group),'小波（已停用）');assert.equal(senderName('unknown','alice',null,group),'unknown');assert.equal(senderName('alice','alice',null,group),'我');
});
