const {test}=require('node:test');
const assert=require('node:assert/strict');
const {spawnSync}=require('node:child_process');
const fs=require('node:fs');
const path=require('node:path');
const {createHash,randomUUID}=require('node:crypto');

test('builds a verified, explicitly scoped trial bundle',()=>{
 const root=path.resolve(__dirname,'..'),out=path.join(root,'build','reports','trial-bundle-'+randomUUID());
 const result=spawnSync('pwsh',['-NoProfile','-File',path.join(root,'tools','build-trial-bundle.ps1'),'-OutputDirectory',out],{cwd:root,encoding:'utf8',timeout:360000});
 assert.equal(result.status,0,`${result.stdout}\n${result.stderr}`);
 const manifest=JSON.parse(fs.readFileSync(path.join(out,'manifest.json'),'utf8'));
 assert.equal(manifest.isolatedMysqlTest,'passed');
 assert.equal(manifest.standaloneChatTest,'passed');
 assert.deepEqual(manifest.files.map(x=>x.path).sort(),['README.md','docs/architecture/msgFlow-OpenAPI业务交接.md','docs/deployment/msgFlow试用部署.md','docs/deployment/双产品试用接入.md','tools/check-trial-prerequisites.ps1','tools/test-container-smoke.ps1','msgflow-app/deploy/Dockerfile','msgflow-app.jar','schema-preview.json','schema/core.sql','schema/workflow.sql','schema/identity.sql'].sort());
 for(const entry of manifest.files){const content=fs.readFileSync(path.join(out,...entry.path.split('/')));assert.equal(entry.sha256,createHash('sha256').update(content).digest('hex'));}
 const plan=JSON.parse(fs.readFileSync(path.join(out,'schema-preview.json'),'utf8'));
 const rendered=require('./render-trial-schema.cjs').renderTrialSchema(plan);
 for(const [name,sql] of Object.entries(rendered))assert.equal(fs.readFileSync(path.join(out,'schema',name+'.sql'),'utf8'),sql);
 assert.equal(plan.executed,false);assert.deepEqual(plan.modules.map(x=>x.module),['core','workflow','identity']);
 assert.ok(plan.modules.find(x=>x.module==='core').files.some(x=>x.path.endsWith('V10__message_reply.sql')));
 assert.ok(plan.modules.find(x=>x.module==='core').files.some(x=>x.path.endsWith('V11__message_mentions.sql')));
 assert.ok(plan.modules.find(x=>x.module==='workflow').files.some(x=>x.path.endsWith('V5__discussion_grant.sql')));
 assert.ok(plan.modules.find(x=>x.module==='workflow').files.some(x=>x.path.endsWith('V6__external_object_discussion.sql')));
 const repeated=spawnSync('pwsh',['-NoProfile','-File',path.join(root,'tools','build-trial-bundle.ps1'),'-OutputDirectory',out],{cwd:root,encoding:'utf8',timeout:30000});
 assert.notEqual(repeated.status,0);assert.equal(createHash('sha256').update(fs.readFileSync(path.join(out,'msgflow-app.jar'))).digest('hex'),manifest.files.find(x=>x.path==='msgflow-app.jar').sha256);
});
