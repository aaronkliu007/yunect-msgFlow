const {test}=require('node:test');
const assert=require('node:assert/strict');
const {spawnSync}=require('node:child_process');
const {createHash}=require('node:crypto');
const script=require('node:path').join(__dirname,'preview-trial-schema.cjs');
function run(...args){return spawnSync(process.execPath,[script,...args],{encoding:'utf8'});}
test('previews the ordered isolated core and workflow SQL without executing it',()=>{
  const result=run();assert.equal(result.status,0,result.stderr);const plan=JSON.parse(result.stdout);
  assert.equal(plan.executed,false);assert.deepEqual(plan.modules.map(x=>x.module),['core','workflow']);
  assert.deepEqual(plan.modules.map(x=>x.files.length),[5,2]);
  for(const module of plan.modules)for(const file of module.files){assert.match(file.path,/\/mysql\/V\d+__.*\.sql$/);assert.match(file.sql,/CREATE TABLE/i);assert.equal(file.sha256,createHash('sha256').update(file.sql,'utf8').digest('hex'));}
  assert.ok(plan.modules[1].files[1].path.endsWith('V3__work_item_card.sql'));
});
test('includes optional IM and direct creation only when requested',()=>{
  const result=run('--im','--direct-create');assert.equal(result.status,0,result.stderr);const plan=JSON.parse(result.stdout);
  assert.deepEqual(plan.modules.map(x=>x.module),['core','workflow','easemob']);
  assert.deepEqual(plan.modules.map(x=>x.files.length),[6,3,1]);
  assert.ok(plan.modules[0].files.at(-1).path.endsWith('V6__message_refresh_outbox.sql'));
  assert.ok(plan.modules[1].files[1].path.endsWith('V2__discussion_creation.sql'));
});
test('includes identity storage only when explicitly requested',()=>{
  const result=run('--identity');assert.equal(result.status,0,result.stderr);const plan=JSON.parse(result.stdout);
  assert.equal(plan.executed,false);const identity=plan.modules.find(x=>x.module==='identity');
  assert.ok(identity);assert.equal(identity.files.length,4);assert.match(identity.files[0].sql,/CREATE TABLE msgflow_identity_account/i);
  assert.match(identity.files[1].sql,/CREATE TABLE msgflow_identity_account_audit/i);
  assert.match(identity.files[2].sql,/CREATE TABLE msgflow_identity_account_administrator/i);
  assert.match(identity.files[3].sql,/CREATE TABLE msgflow_identity_bootstrap/i);
  for(const file of identity.files)assert.equal(file.sha256,createHash('sha256').update(file.sql,'utf8').digest('hex'));
});
test('previews group chat and Open API handoff tables when enabled',()=>{
  const result=run('--group','--open-api','--identity');assert.equal(result.status,0,result.stderr);
  const plan=JSON.parse(result.stdout);assert.equal(plan.executed,false);
  const core=plan.modules.find(x=>x.module==='core'),workflow=plan.modules.find(x=>x.module==='workflow');
  assert.ok(core.files.some(x=>x.path.endsWith('V7__group_conversation.sql')));
  assert.deepEqual(workflow.files.slice(-2).map(x=>x.path.split('/').at(-1)),['V4__external_discussion_link.sql','V5__discussion_grant.sql']);
  assert.ok(plan.modules.some(x=>x.module==='identity'));
});
test('rejects unknown and repeated arguments without printing a partial plan',()=>{
  for(const args of [['--apply'],['--im','--im']]){const result=run(...args);assert.notEqual(result.status,0);assert.equal(result.stdout,'');}
});

test('read-state schema is opt-in and belongs to the core database',()=>{
 const {spawnSync}=require('node:child_process');const result=spawnSync(process.execPath,[require('node:path').join(__dirname,'preview-trial-schema.cjs'),'--read-state'],{encoding:'utf8'});assert.equal(result.status,0);const modules=JSON.parse(result.stdout).modules;assert.ok(modules.find(x=>x.module==='core').files.some(x=>x.path.endsWith('V8__message_read_state.sql')));assert.ok(modules.find(x=>x.module==='core').files.some(x=>x.path.endsWith('V9__message_order.sql')));
});

test('reply schema is opt-in and belongs to the core database',()=>{
 const {spawnSync}=require('node:child_process');const result=spawnSync(process.execPath,[require('node:path').join(__dirname,'preview-trial-schema.cjs'),'--replies'],{encoding:'utf8'});assert.equal(result.status,0);const modules=JSON.parse(result.stdout).modules;assert.ok(modules.find(x=>x.module==='core').files.some(x=>x.path.endsWith('V10__message_reply.sql')));
});
test('mention migration is included when requested',()=>{const {spawnSync}=require('node:child_process');const r=spawnSync(process.execPath,[script,'--group','--read-state','--mentions'],{encoding:'utf8'});assert.equal(r.status,0);const core=JSON.parse(r.stdout).modules.find(x=>x.module==='core').files;assert.ok(core.some(x=>x.path.endsWith('V11__message_mentions.sql')));});
test('object links schema is opt-in and included in the workflow module',()=>{const result=spawnSync(process.execPath,[script,'--object-links'],{encoding:'utf8'});assert.equal(result.status,0,result.stderr);const workflow=JSON.parse(result.stdout).modules.find(x=>x.module==='workflow');assert.ok(workflow.files.some(x=>x.path.endsWith('V6__external_object_discussion.sql')));});
test('documented full trial preview includes mention and object link schemas',()=>{const doc=require('node:fs').readFileSync(require('node:path').join(__dirname,'../docs/deployment/msgFlow试用部署.md'),'utf8');const command=doc.match(/node tools\/preview-trial-schema\.cjs[^\r\n]+/);assert.ok(command);const flags=command[0].split(/\s+/).filter(x=>x.startsWith('--'));const result=spawnSync(process.execPath,[script,...flags],{encoding:'utf8'});assert.equal(result.status,0,result.stderr);const plan=JSON.parse(result.stdout);assert.ok(plan.modules.find(x=>x.module==='core').files.some(x=>x.path.endsWith('V11__message_mentions.sql')));assert.ok(plan.modules.find(x=>x.module==='workflow').files.some(x=>x.path.endsWith('V6__external_object_discussion.sql')));});
