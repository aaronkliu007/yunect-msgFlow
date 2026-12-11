const {test}=require('node:test');
const assert=require('node:assert/strict');
const {spawnSync}=require('node:child_process');
const path=require('node:path');
const {renderTrialSchema}=require('./render-trial-schema.cjs');

function preview(){
 const result=spawnSync(process.execPath,[path.join(__dirname,'preview-trial-schema.cjs'),'--identity','--group','--open-api','--read-state','--replies','--mentions','--object-links'],{encoding:'utf8'});
 assert.equal(result.status,0,result.stderr);return JSON.parse(result.stdout);
}
test('produces one ordered reviewable SQL file per module using the exact verified source',()=>{
 const plan=preview(),files=renderTrialSchema(plan);
 assert.deepEqual(Object.keys(files),['core','workflow','identity']);
 for(const module of plan.modules){let pos=0;for(const file of module.files){
  const next=files[module.module].indexOf(file.sql,pos);assert.ok(next>=pos,file.path);pos=next+file.sql.length;
 }}
 assert.match(files.core,/V9__message_order\.sql/);assert.match(files.core,/V11__message_mentions\.sql/);assert.match(files.workflow,/V5__discussion_grant\.sql/);assert.match(files.workflow,/V6__external_object_discussion\.sql/);
});
test('rejects tampered, duplicate or reordered schema instead of creating misleading output',()=>{
 const plan=preview();plan.modules[0].files[0].sql+='\nDROP TABLE x;';assert.throws(()=>renderTrialSchema(plan));
 const duplicated=preview();duplicated.modules.push(duplicated.modules[0]);assert.throws(()=>renderTrialSchema(duplicated));
 const reordered=preview();reordered.modules[0].files.reverse();assert.throws(()=>renderTrialSchema(reordered));
});

test('renders optional Easemob mapping and core refresh schemas',()=>{
 const result=spawnSync(process.execPath,[path.join(__dirname,'preview-trial-schema.cjs'),'--im','--identity','--group','--open-api','--read-state','--replies'],{encoding:'utf8'});
 assert.equal(result.status,0,result.stderr);
 const files=renderTrialSchema(JSON.parse(result.stdout));
 assert.match(files.core,/V6__message_refresh_outbox\.sql/);
 assert.match(files.easemob,/V1__account_mapping\.sql/);
});