const {test}=require('node:test');
const assert=require('node:assert/strict');
const {reference,safeReference,referenceLabel}=require('../msgflow-app/src/main/resources/static/assets/devflow-reference.js');
test('labels only trusted references without revealing business content',()=>{
  const origin='https://devflow.example.test',id='48ce90ea-6206-46a6-b00a-a2c7356a9046';
  for(const [kind,label] of [['work-item','工作项'],['requirement','需求'],['test-case','测试用例']]){
    const link=reference(origin,kind,'team','project',id);
    assert.equal(referenceLabel(link,origin),label);
    assert.equal(referenceLabel(link, 'https://another.example.test'),null);
    assert.equal(referenceLabel(link+'&secret=x',origin),null);
  }
  assert.equal(referenceLabel('普通消息',origin),null);
});
test('recognizes only exact DevFlow references without credentials or extra parameters',()=>{
  const origin='https://devflow.example.test',id='48ce90ea-6206-46a6-b00a-a2c7356a9046';
  const link=reference(origin,'requirement','team','project',id);
  const caseLink=reference(origin,'test-case','team','project',id);
  assert.equal(safeReference(caseLink,origin),true);
  assert.equal(safeReference(caseLink+'&secret=x',origin),false);
  assert.equal(safeReference(link,origin),true);
  assert.equal(safeReference(link+'&secret=x',origin),false);
  assert.equal(safeReference(link.replace(origin,'https://other.example.test'),origin),false);
  assert.equal(safeReference('javascript:alert(1)',origin),false);
  assert.throws(()=>reference(origin,'work-item','team','project','not-a-uuid'));
});
