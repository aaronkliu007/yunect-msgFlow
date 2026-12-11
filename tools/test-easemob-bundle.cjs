const {test}=require('node:test');
const assert=require('node:assert/strict');
const {spawnSync}=require('node:child_process');
const fs=require('node:fs'),path=require('node:path');
const {randomUUID,createHash}=require('node:crypto');
test('builds an optional Easemob candidate with verified module schemas',()=>{
 const root=path.resolve(__dirname,'..'),out=path.join(root,'build','reports','easemob-candidate-'+randomUUID());
 const run=spawnSync('pwsh',['-NoProfile','-File',path.join(root,'tools','build-trial-bundle.ps1'),'-OutputDirectory',out,'-Easemob'],{cwd:root,encoding:'utf8',timeout:480000});
 assert.equal(run.status,0,`${run.stdout}\n${run.stderr}`);
 const manifest=JSON.parse(fs.readFileSync(path.join(out,'manifest.json'),'utf8'));
 assert.equal(manifest.isolatedMysqlTest,'passed');assert.equal(manifest.standaloneChatTest,'passed');assert.equal(manifest.easemobLiveTest,'not-run');
 for(const file of manifest.files)assert.equal(createHash('sha256').update(fs.readFileSync(path.join(out,...file.path.split('/')))).digest('hex'),file.sha256,file.path);
 const files=manifest.files.map(x=>x.path);for(const file of ['schema/easemob.sql','docs/环信开发接入.md','msgflow-app.jar'])assert.ok(files.includes(file),file);
 const plan=JSON.parse(fs.readFileSync(path.join(out,'schema-preview.json'),'utf8'));assert.equal(plan.executed,false);assert.deepEqual(plan.modules.map(x=>x.module),['core','workflow','easemob','identity']);
 assert.ok(plan.modules[0].files.some(f=>f.path.endsWith('V6__message_refresh_outbox.sql')));
 const jar=spawnSync('jar',['tf',path.join(out,'msgflow-app.jar')],{encoding:'utf8'});assert.equal(jar.status,0,jar.stderr);
 assert.match(jar.stdout,/BOOT-INF\/lib\/msgflow-im-delivery-[^/]+\.jar/);assert.match(jar.stdout,/BOOT-INF\/lib\/msgflow-im-easemob-[^/]+\.jar/);assert.match(jar.stdout,/BOOT-INF\/classes\/static\/assets\/easemob-refresh\.js/);
 assert.match(fs.readFileSync(path.join(out,'README.md'),'utf8'),/尚未.*真实环信/);
});
