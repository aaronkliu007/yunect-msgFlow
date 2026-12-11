'use strict';
// 只读取固定仓库文件，不连接数据库、不执行 SQL，也不生成权限或账号。
const fs=require('node:fs');
const path=require('node:path');
const {createHash}=require('node:crypto');
const args=process.argv.slice(2),allowed=new Set(['--im','--direct-create','--identity','--group','--open-api','--read-state','--replies','--mentions','--object-links']);
if(args.some(arg=>!allowed.has(arg))||new Set(args).size!==args.length||(args.includes('--mentions')&&(!args.includes('--group')||!args.includes('--read-state')))){process.stderr.write('仅支持 --im、--direct-create、--identity、--group 、--open-api 、--read-state 、--replies、--mentions 和 --object-links，参数不可重复。\n');process.exitCode=1;}
else {
  const root=path.resolve(__dirname,'..');
  const core='msgflow-core/src/main/resources/db/core/mysql/';
  const workflow='msgflow-workflow/src/main/resources/db/workflow/mysql/';
  const im='msgflow-im-easemob/src/main/resources/db/easemob/mysql/';
  const identity='msgflow-identity/src/main/resources/db/identity/mysql/';
  const modules=[{module:'core',files:[core+'V1__message_read_model.sql',core+'V2__direct_conversation.sql',core+'V3__employee_directory.sql',core+'V4__directory_roles.sql',core+'V5__directory_audit.sql',...(args.includes('--im')?[core+'V6__message_refresh_outbox.sql']:[]),...(args.includes('--group')?[core+'V7__group_conversation.sql']:[]),...(args.includes('--read-state')?[core+'V8__message_read_state.sql',core+'V9__message_order.sql']:[]),...(args.includes('--replies')?[core+'V10__message_reply.sql']:[]),...(args.includes('--mentions')?[core+'V11__message_mentions.sql']:[])]},
    {module:'workflow',files:[workflow+'V1__discussion_link.sql',...(args.includes('--direct-create')?[workflow+'V2__discussion_creation.sql']:[]),workflow+'V3__work_item_card.sql',...(args.includes('--open-api')?[workflow+'V4__external_discussion_link.sql',workflow+'V5__discussion_grant.sql']:[]),...(args.includes('--object-links')?[workflow+'V6__external_object_discussion.sql']:[])]},
    ...(args.includes('--im')?[{module:'easemob',files:[im+'V1__account_mapping.sql']}]:[]),
    ...(args.includes('--identity')?[{module:'identity',files:[identity+'V1__account.sql',identity+'V2__account_audit.sql',identity+'V3__account_administrator.sql',identity+'V4__bootstrap.sql']}]:[])];
  try {
    const plan={executed:false,description:'仅供审阅的 MySQL 8 测试模型；目标库、数据库账号、权限及正式迁移须另行确认。',
      modules:modules.map(module=>({module:module.module,files:module.files.map(relative=>{
        const sql=fs.readFileSync(path.join(root,relative),'utf8');
        return {path:relative,sha256:createHash('sha256').update(sql,'utf8').digest('hex'),sql};
      })}))};
    process.stdout.write(JSON.stringify(plan,null,2)+'\n');
  }catch(_){process.stderr.write('无法读取完整的预览脚本，未生成预览。\n');process.exitCode=1;}
}
