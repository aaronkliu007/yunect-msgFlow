const {test}=require('node:test');
const assert=require('node:assert/strict');
const {spawnSync}=require('node:child_process');
const fs=require('node:fs');
const os=require('node:os');
const path=require('node:path');

test('validates deployment SQL against the actual packaged module resources',()=>{
 const root=path.resolve(__dirname,'..');
 const jar=path.join(root,'msgflow-app/target/msgflow-app-0.1.0-SNAPSHOT.jar');
 assert.ok(fs.existsSync(jar),'build the application JAR before running this test');
 const result=spawnSync(process.execPath,[path.join(root,'tools/preview-trial-schema.cjs'),'--identity','--group','--open-api','--read-state','--replies','--mentions','--object-links'],{encoding:'utf8'});
 assert.equal(result.status,0,result.stderr);
 const dir=fs.mkdtempSync(path.join(os.tmpdir(),'msgflow-schema-test-'));
 try {
  const preview=path.join(dir,'preview.json');
  const run=()=>spawnSync('pwsh',['-NoProfile','-File',path.join(root,'tools/verify-trial-schema-jar.ps1'),'-Jar',jar,'-Preview',preview],{encoding:'utf8'});
  fs.writeFileSync(preview,result.stdout);
  let verification=run(); assert.equal(verification.status,0,verification.stderr);
  const altered=JSON.parse(result.stdout); altered.modules[0].files[0].sql+='\n-- changed after build';
  fs.writeFileSync(preview,JSON.stringify(altered));
  verification=run(); assert.notEqual(verification.status,0,'changed SQL must be rejected');
  const rehashed=JSON.parse(result.stdout); rehashed.modules[0].files[0].sql+='\n-- altered';rehashed.modules[0].files[0].sha256=require('node:crypto').createHash('sha256').update(rehashed.modules[0].files[0].sql,'utf8').digest('hex');fs.writeFileSync(preview,JSON.stringify(rehashed));verification=run();assert.notEqual(verification.status,0,'SQL with recomputed hash must still match the JAR');
  const missing=JSON.parse(result.stdout); missing.modules[0].files[0].path='msgflow-core/src/main/resources/db/core/mysql/V999__missing.sql';
  fs.writeFileSync(preview,JSON.stringify(missing));
  verification=run(); assert.notEqual(verification.status,0,'missing JAR resource must be rejected');
 } finally {fs.rmSync(dir,{recursive:true,force:true});}
});
