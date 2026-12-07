const {test}=require('node:test');const assert=require('node:assert/strict');
const {saveEmployee}=require('../msgflow-app/src/main/resources/static/assets/directory-save.js');
const input={subjectId:'bob',displayName:'小李',organization:'研发',enabled:true,version:1};
test('recovers an uncertain save only when the authorized current record matches',async()=>{
  const saved={...input,version:2};let reads=0;
  assert.deepEqual(await saveEmployee(input,async()=>{throw new Error('lost')},async()=>{reads++;return saved}),{kind:'saved',employee:saved});assert.equal(reads,1);
  assert.equal((await saveEmployee(input,async()=>{throw new Error('lost')},async()=>({...saved,displayName:'他人修改'}))).kind,'conflict');
  assert.equal((await saveEmployee(input,async()=>{throw new Error('lost')},async()=>{throw new Error('offline')})).kind,'uncertain');
});
test('rejects incorrect receipts and propagates authentication failures',async()=>{
  const invalid=await saveEmployee(input,async()=>({...input,version:9}),async()=>{throw new Error('offline')});assert.equal(invalid.kind,'uncertain');
  await assert.rejects(()=>saveEmployee(input,async()=>{throw Object.assign(new Error('login'),{login:true})},async()=>null));
});
