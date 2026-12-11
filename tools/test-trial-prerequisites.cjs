const {test}=require('node:test');
const assert=require('node:assert/strict');
const {spawnSync}=require('node:child_process');
const {createHash}=require('node:crypto');
const fs=require('node:fs');
const path=require('node:path');
const net=require('node:net');
const os=require('node:os');

const root=path.resolve(__dirname,'..'),reports=path.join(root,'build','reports');
fs.mkdirSync(reports,{recursive:true});
function fixture(){
 const dir=fs.mkdtempSync(path.join(reports,'trial-preflight-test-'));
 const create=(name,files,extra)=>{const base=path.join(dir,name);fs.mkdirSync(base);const entries=files.map(item=>{const target=path.join(base,...item.split('/'));fs.mkdirSync(path.dirname(target),{recursive:true});fs.writeFileSync(target,'fixture');return {path:item,sha256:createHash('sha256').update('fixture').digest('hex')};});const manifest={...extra,files:entries};fs.writeFileSync(path.join(base,'manifest.json'),JSON.stringify(manifest));return {base,manifest};};
 return {msg:create('msg',['msgflow-app.jar','schema-preview.json','schema/core.sql','schema/workflow.sql','schema/identity.sql','docs/deployment/msgFlow试用部署.md','docs/deployment/双产品试用接入.md'],{isolatedMysqlTest:'passed',standaloneChatTest:'passed'}),dev:create('dev',['devflow-app.jar','schema-preview.json','web/index.html','docs/integrations/devflow-open-api.md'],{devflowDatabaseMode:'shared-test-only'})};
}
function run(f){return spawnSync('pwsh',['-NoProfile','-File',path.join(root,'tools/check-trial-prerequisites.ps1'),'-MsgFlowBundle',f.msg.base,'-DevFlowBundle',f.dev.base,'-BindAddress','127.0.0.1'],{encoding:'utf8',timeout:30000});}
function save(b){fs.writeFileSync(path.join(b.base,'manifest.json'),JSON.stringify(b.manifest));}

test('rejects a modified bundle before considering deployment',()=>{const f=fixture();fs.writeFileSync(path.join(f.msg.base,'msgflow-app.jar'),'modified');const r=run(f);assert.notEqual(r.status,0);assert.match(r.stderr+r.stdout,/文件校验失败/);});
test('rejects paths outside the bundle',()=>{const f=fixture();f.msg.manifest.files[0].path='../outside';save(f.msg);const r=run(f);assert.notEqual(r.status,0);assert.match(r.stderr+r.stdout,/无效路径/);});
test('rejects duplicate manifest entries',()=>{const f=fixture();f.dev.manifest.files.push(f.dev.manifest.files[0]);save(f.dev);const r=run(f);assert.notEqual(r.status,0);assert.match(r.stderr+r.stdout,/重复路径/);});
test('requires a non-loopback local binding',()=>{const f=fixture();const r=run(f);assert.notEqual(r.status,0);assert.match(r.stderr+r.stdout,/本机非环回 IPv4/);});
async function unusedPort(){return new Promise((resolve,reject)=>{const s=net.createServer();s.once('error',reject);s.listen(0,'127.0.0.1',()=>{const p=s.address().port;s.close(error=>error?reject(error):resolve(p));});});}
test('checks the independent product without a DevFlow bundle on localhost',async()=>{const f=fixture();f.msg.manifest.files=f.msg.manifest.files.filter(x=>!['schema/workflow.sql','docs/deployment/双产品试用接入.md'].includes(x.path));save(f.msg);const port=await unusedPort();const r=spawnSync('pwsh',['-NoProfile','-NonInteractive','-File',path.join(root,'tools/check-trial-prerequisites.ps1'),'-MsgFlowBundle',f.msg.base,'-BindAddress','127.0.0.1','-Ports',String(port)],{encoding:'utf8',timeout:30000});assert.equal(r.status,0,r.stderr+r.stdout);const result=JSON.parse(r.stdout);assert.equal(result.mode,'standalone');assert.equal(result.bindAddress,'127.0.0.1');assert.deepEqual(result.ports,[port]);assert.equal(result.devFlowFiles,0);assert.equal(result.devFlowDatabaseMode,null);assert.ok(result.remaining.every(x=>!x.includes('DevFlow')));});
test('checks both products when a DevFlow bundle is supplied',async t=>{const address=Object.values(os.networkInterfaces()).flat().find(x=>x.family==='IPv4'&&!x.internal)?.address;if(!address){t.skip('no local non-loopback IPv4');return;}const f=fixture(),port=await unusedPort();const r=spawnSync('pwsh',['-NoProfile','-NonInteractive','-File',path.join(root,'tools/check-trial-prerequisites.ps1'),'-MsgFlowBundle',f.msg.base,'-DevFlowBundle',f.dev.base,'-BindAddress',address,'-Ports',String(port)],{encoding:'utf8',timeout:30000});assert.equal(r.status,0,r.stderr+r.stdout);const result=JSON.parse(r.stdout);assert.equal(result.mode,'cross-product');assert.equal(result.devFlowDatabaseMode,'shared-test-only');assert.equal(result.devFlowFiles,4);assert.deepEqual(result.ports,[port]);});
test('does not silently accept an explicitly empty DevFlow bundle',()=>{const f=fixture();const r=spawnSync('pwsh',['-NoProfile','-NonInteractive','-File',path.join(root,'tools/check-trial-prerequisites.ps1'),'-MsgFlowBundle',f.msg.base,'-DevFlowBundle','','-BindAddress','127.0.0.1'],{encoding:'utf8',timeout:30000});assert.notEqual(r.status,0);assert.match(r.stderr+r.stdout,/DevFlow/);});
