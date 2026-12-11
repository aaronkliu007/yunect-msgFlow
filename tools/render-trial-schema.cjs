'use strict';
const fs=require('node:fs'),path=require('node:path'),{createHash}=require('node:crypto');

// Only renders already previewed SQL; this tool never connects to a database.
function renderTrialSchema(plan){
 if(!plan||plan.executed!==false||!Array.isArray(plan.modules)||!plan.modules.length)throw Error('Invalid schema preview');
 const rendered=Object.create(null),allowed=new Set(['core','workflow','identity','easemob']);
 for(const module of plan.modules){
  const name=module?.module;if(!allowed.has(name)||Object.hasOwn(rendered,name)||!Array.isArray(module.files)||!module.files.length)throw Error('Invalid module');
  let previous=0;const parts=[];
  for(const file of module.files){
   const sourceModule=name==='easemob'?'im-easemob':name;
   const prefix=`msgflow-${sourceModule}/src/main/resources/db/${name}/mysql/`;
   if(typeof file?.path!=='string'||!file.path.startsWith(prefix))throw Error('Invalid schema path');
   const filename=file.path.slice(prefix.length),match=/^V([1-9][0-9]*)__([A-Za-z0-9_]+)\.sql$/.exec(filename);
   if(!match||Number(match[1])<=previous||!Number.isSafeInteger(Number(match[1])))throw Error('Invalid schema order');
   previous=Number(match[1]);
   if(typeof file.sql!=='string'||!file.sql.trimEnd().endsWith(';')||typeof file.sha256!=='string'||createHash('sha256').update(file.sql,'utf8').digest('hex')!==file.sha256)throw Error('Invalid schema content');
   parts.push(`-- ${filename}\n${file.sql}\n`);
  }
  rendered[name]=parts.join('\n');
 }
 return rendered;
}
module.exports={renderTrialSchema};
if(require.main===module){
 try{
  if(process.argv.length!==4)throw Error('Invalid arguments');
  const preview=JSON.parse(fs.readFileSync(process.argv[2],'utf8')),files=renderTrialSchema(preview),dir=process.argv[3];
  fs.mkdirSync(dir,{recursive:true});
  for(const [name,sql] of Object.entries(files))fs.writeFileSync(path.join(dir,name+'.sql'),sql,{encoding:'utf8',flag:'wx'});
 }catch(_){process.stderr.write('无法生成模块 SQL；请检查预览和输出目录。\n');process.exitCode=1;}
}
