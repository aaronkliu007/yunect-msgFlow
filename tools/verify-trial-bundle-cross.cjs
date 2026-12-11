'use strict';
const fs=require('node:fs'),path=require('node:path'),crypto=require('node:crypto');
const {renderTrialSchema}=require('./render-trial-schema.cjs');
const required=['msgflow-app.jar','schema-preview.json','schema/core.sql','schema/identity.sql','schema/workflow.sql'];
const requiredSchemas={core:['V1__message_read_model.sql','V2__direct_conversation.sql','V3__employee_directory.sql','V4__directory_roles.sql','V5__directory_audit.sql','V7__group_conversation.sql','V8__message_read_state.sql','V9__message_order.sql','V10__message_reply.sql','V11__message_mentions.sql'],workflow:['V1__discussion_link.sql','V3__work_item_card.sql','V4__external_discussion_link.sql','V5__discussion_grant.sql','V6__external_object_discussion.sql'],identity:['V1__account.sql','V2__account_audit.sql','V3__account_administrator.sql','V4__bootstrap.sql']};
function verifyTrialBundleForCrossTest(bundle,jar){
 const root=path.resolve(bundle),target=path.resolve(jar);const manifest=JSON.parse(fs.readFileSync(path.join(root,'manifest.json'),'utf8').replace(/^\uFEFF/,''));
 if(!manifest||!Array.isArray(manifest.files))throw Error('Invalid bundle manifest');
 const hashes=new Map();for(const item of manifest.files){if(!item||typeof item.path!=='string'||typeof item.sha256!=='string'||!/^[a-fA-F0-9]{64}$/.test(item.sha256))throw Error('Invalid bundle entry');const key=item.path.toLowerCase();if(hashes.has(key))throw Error('Duplicate bundle entry');hashes.set(key,item.sha256.toLowerCase());}
 const digest=file=>{if(!fs.lstatSync(file).isFile())throw Error('Missing bundle file');return crypto.createHash('sha256').update(fs.readFileSync(file)).digest('hex');};
 for(const name of required){const expected=hashes.get(name.toLowerCase());if(!expected||digest(path.join(root,...name.split('/')))!==expected)throw Error('Bundle integrity check failed');}
 const plan=JSON.parse(fs.readFileSync(path.join(root,'schema-preview.json'),'utf8').replace(/^\uFEFF/,''));const rendered=renderTrialSchema(plan);
 for(const [module,names] of Object.entries(requiredSchemas)){const entry=plan.modules.find(x=>x.module===module);if(!entry||names.some(name=>!entry.files.some(x=>x.path.endsWith('/'+name))))throw Error('Bundle schema is incomplete');}
 for(const [module,sql] of Object.entries(rendered)){const name='schema/'+module+'.sql',file=path.join(root,'schema',module+'.sql');if(!hashes.has(name)||digest(file)!==hashes.get(name)||!fs.readFileSync(file).equals(Buffer.from(sql,'utf8')))throw Error('Rendered schema differs from preview');}
 if(digest(target)!==hashes.get('msgflow-app.jar'))throw Error('Bundle and tested application differ');
 return path.join(root,'schema');
}
module.exports={verifyTrialBundleForCrossTest};
if(require.main===module){try{if(process.argv.length!==4)throw Error('Invalid arguments');verifyTrialBundleForCrossTest(process.argv[2],process.argv[3]);process.stdout.write('PASS: bundle application and module schema hashes match.\n');}catch(_){process.stderr.write('试用包程序或表结构校验失败。\n');process.exitCode=1;}}
