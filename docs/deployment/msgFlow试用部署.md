# msgFlow 电脑端试用部署

这份步骤用于在已有 MySQL 8 的受控测试环境中部署独立 msgFlow。每个产品管理自己的账号和权限；Identity、Platform、环信和真实 AI 模型都不是启动前提。msgFlow 的账号、聊天和工作协作分别使用独立数据库及专用账号；不要让一个模块的账号读取其他模块的表。以下命令只生成预览或启动程序，不会自动创建目标数据库、数据库用户或执行迁移。

## 1. 构建和预览数据库结构

在仓库根目录运行：

```powershell
mvn -Pworkflow -pl msgflow-app -am -DskipTests package
node tools/preview-trial-schema.cjs --identity --group --open-api --read-state --replies > schema-preview.json
```

构建产物是 `msgflow-app/target/msgflow-app-0.1.0-SNAPSHOT.jar`。预览 JSON 按 `identity`、`core`、`workflow` 列出所属模块、顺序、SQL 和 SHA-256；它不会连接数据库。确认目标和授权后，由数据库管理员分别在各模块专用库按预览顺序执行对应 SQL。该预览文件可能包含完整表结构，请按环境约定保存；不要提交本地凭据。后续升级应使用经过验证的迁移流程，本试用步骤不支持对已有库重复执行初始脚本。 已部署 V8 的测试环境需要先停掉全部消息写入实例，单独预览并执行核心库 V9，再将所有实例更新为同一版本并同时启用未读配置；不要重复执行 V1–V8，也不要与旧写入实例混跑。

使用试用交付包时，也可审阅 `schema/identity.sql`、`schema/core.sql` 和 `schema/workflow.sql`。每个文件已按该模块预览中的顺序汇总，分别对应账号、聊天和工作协作的独立空库；文件生成时不会连接数据库。执行前仍需确认数据库、账号和授权，不能把三个脚本执行到同一个库或用于已有业务库的升级。

## 2. 创建首位管理员

准备已完成结构初始化的空账号库，进入交互式终端运行。Windows 终端如果中文提示乱码，可先在该终端执行 `chcp 65001`，再启动命令：

```powershell
java '-Dloader.main=com.yunect.msgflow.app.AccountBootstrapCommand' -cp 'msgflow-app/target/msgflow-app-0.1.0-SNAPSHOT.jar' org.springframework.boot.loader.launch.PropertiesLauncher
```

按提示输入账号库地址、数据库账号、租户标识、管理员主体标识和登录名，密码通过终端隐藏输入。该命令展示目标并要求确认；只支持空账号库首次引导，不创建表或数据库用户。已在 Windows 交互式终端和隔离 MySQL 测试首次创建与重复引导拒绝；实际目标库仍需由部署者确认。管理员登录后，在员工管理中先建立自己和同事的员工记录，再通过登录账号管理为同事开通账号，即可发起单聊或群聊。 登录后通讯录或群聊状态暂时读取失败时，页面会在连接恢复后自动重试。

## 3. 配置并启动

将下列配置注入运行进程的环境变量；密码放在部署环境的密钥管理中，不要写入仓库或命令行历史。`<...>` 表示需要由部署者提供的值：

| 环境变量 | 作用 |
| --- | --- |
| `SPRING_DATASOURCE_URL`、`SPRING_DATASOURCE_USERNAME`、`SPRING_DATASOURCE_PASSWORD` | 聊天模块专用 MySQL 库及账号 |
| `MSGFLOW_ACCOUNTS_STORAGE_URL`、`MSGFLOW_ACCOUNTS_STORAGE_USERNAME`、`MSGFLOW_ACCOUNTS_STORAGE_PASSWORD` | 账号模块专用 MySQL 库及账号 |
| `MSGFLOW_WORKFLOW_STORAGE_URL`、`MSGFLOW_WORKFLOW_STORAGE_USERNAME`、`MSGFLOW_WORKFLOW_STORAGE_PASSWORD` | 工作协作模块专用 MySQL 库及账号 |
| `MSGFLOW_ACCOUNTS_STORAGE_ENABLED`、`MSGFLOW_ACCOUNTS_ENABLED` | 均设为 `true`，启用账号存储及自有登录 |
| `MSGFLOW_ACCOUNTS_TENANT_ID` | 与首次管理员引导时的租户一致 |
| `MSGFLOW_CORE_STORAGE_ENABLED`、`MSGFLOW_CORE_DIRECTORY_ENABLED`、`MSGFLOW_CORE_DIRECT_ENABLED`、`MSGFLOW_CORE_GROUP_ENABLED` | 均设为 `true`，启用聊天、目录、单聊和群聊 |
| `MSGFLOW_CORE_READ_STATE_ENABLED` | 设为 `true`，启用已部署 V8、V9 表结构的未读提示及会话内消息顺序 |
| `MSGFLOW_CORE_REPLIES_ENABLED` | 设为 `true`，启用已部署 V10 表结构的引用回复 |
| `MSGFLOW_DIRECTORY_ADMINISTRATORS` | 配置为 `<租户标识>:<管理员主体标识>`，与首次引导一致 |
| `MSGFLOW_WORKFLOW_STORAGE_ENABLED`、`MSGFLOW_MODULES_WORKFLOW_ENABLED` | 均设为 `true`，启用工作协作模块 |

运行 `java -jar msgflow-app/target/msgflow-app-0.1.0-SNAPSHOT.jar`。默认仅监听 `127.0.0.1`；要从其他设备访问，需配置实际绑定地址和 HTTPS。会话 Cookie 默认要求 HTTPS。仅在本机 HTTP 临时调试时，可将 `MSGFLOW_SESSION_COOKIE_SECURE=false`，正式环境应保持安全 Cookie。服务端口使用 Spring Boot 的 `SERVER_PORT` 配置。

如果只启用独立聊天，可以关闭工作协作模块并省略其数据库配置；此时消息选择和工作项草稿入口不会显示。能力检查短暂失败时，页面会在连接恢复后自动重试，不影响已有聊天。

启用引用回复时，所有消息写入实例须升级至支持该功能的同一版本并统一开启配置，不要与旧版或未开启配置的写入实例混跑。

## 4. 可选：与 DevFlow 交接讨论

在受控终端中用足够随机的接入密钥生成哈希；Windows 终端如果中文提示乱码，同样可先执行 `chcp 65001`：

```powershell
java '-Dloader.main=com.yunect.msgflow.app.OpenApiKeyHashCommand' -cp 'msgflow-app/target/msgflow-app-0.1.0-SNAPSHOT.jar' org.springframework.boot.loader.launch.PropertiesLauncher
```

命令不接收命令行密钥，不回显原文；输入至少 32 个可见 ASCII 字符后，输出供 msgFlow 使用的哈希。将原始密钥通过部署密钥管理提供给 DevFlow，将哈希提供给 msgFlow；不要把任一值放进源码或聊天记录。

在 msgFlow 的环境变量中另设 `MSGFLOW_OPENAPI_ENABLED=true`、`MSGFLOW_OPENAPI_CLIENT_ID=devflow`、`MSGFLOW_OPENAPI_TENANT_ID=<msgFlow租户>`、`MSGFLOW_OPENAPI_CLIENT_ORIGIN=<DevFlow的HTTPS地址>`、`MSGFLOW_OPENAPI_KEY_HASH=<哈希>` 和 `MSGFLOW_MODULES_WORKFLOW_OPEN_GRANTS_ENABLED=true`。该版本支持一个接入产品和一个 msgFlow 租户。

DevFlow 使用自身账号登录。服务端启用 `devflow.local-auth.enabled=true`、`yun.oidc.mode=off`、`devflow.authorization.mode=database`、`devflow.project.api.enabled=true` 和 `devflow.work-item.api.enabled=true`，并完成 DevFlow 自己的账号、租户和项目初始化。另配置 `devflow.msgflow.open-api.enabled=true`、`devflow.msgflow.open-api.origin=<msgFlow的HTTPS地址>`、`devflow.msgflow.open-api.key=<原始密钥>`；内网地址还需配置 `devflow.msgflow.open-api.networks`。DevFlow 前端**构建时**设置 `VITE_LOCAL_AUTH=true` 才显示本地登录界面，并在 DevFlow 服务端运行时设置 `devflow.msgflow.public-origin` 为员工浏览器可访问的 msgFlow HTTPS 根地址，以显示返回讨论入口；该公开地址可与服务端调用 Open API 的地址不同，修改公开地址不需要重新构建前端。旧部署仍可在前端构建时设置 `VITE_MSGFLOW_ORIGIN`，但服务端配置优先。DevFlow 当前本地认证与 OIDC 不能同时启用，本次试用不需要 Identity。

DevFlow 的首次本地账号和租户初始化及其共享测试库限制见 DevFlow 仓库 `docs/integrations/devflow-open-api.md`；跨产品测试不代表其分库试点或正式部署已经验收。接入使用可信证书和 HTTPS；若通过反向代理终止 TLS，应用必须只接受可信代理的转发信息。

### 在聊天中直接创建工作项

完成上述双方交接配置后，如需在 msgFlow 中直接选择 DevFlow 项目并创建工作项，还需在 msgFlow 进程中设置：

| 环境变量 | 作用 |
| --- | --- |
| `MSGFLOW_DEVFLOW_APIKEY_ENABLED` | 设为 `true`，启用使用员工本人 DevFlow API Key 的查询与创建入口 |
| `MSGFLOW_DEVFLOW_ORIGIN` | msgFlow 服务端访问 DevFlow API 的 HTTPS 根地址 |
| `MSGFLOW_DEVFLOW_WEB_ORIGIN` | 员工浏览器访问 DevFlow 的 HTTPS 根地址，可与服务端地址不同 |
| `MSGFLOW_DEVFLOW_NETWORKS` | DevFlow 使用内网地址时，配置允许访问的目标 CIDR 网段；按实际网络最小范围填写 |

服务端地址和浏览器地址均应使用受信证书，不带路径、查询参数或片段。msgFlow 服务器需要能访问 DevFlow API；DevFlow 仍需通过前述 msgFlow Open API 完成讨论关联。该入口默认关闭，不影响 msgFlow 独立登录和聊天。

员工先在自己的 DevFlow 账号中创建 API Key，至少授予 `work-items:read` 和 `work-items:write`，并确保本人对目标项目拥有查看、创建和更新工作项的权限。创建密钥和项目授权的方法见 DevFlow 的 `docs/integrations/devflow-open-api.md`。不要使用管理员密钥代替其他员工；密钥仅在当前弹窗输入，不放入聊天消息或链接。

在 msgFlow 中选择讨论消息，生成草稿并点击“交接至 DevFlow”，再选择“直接创建工作项”；输入本人密钥，选择租户和有权限的项目，填写标题及类型后创建。创建并关联成功后，系统将工作项入口发送到原会话；发送结果未确认时可单独重试发送，不重新创建工作项。会话成员打开链接时，DevFlow 仍会检查其各自的项目权限。若创建结果未确认，保留页面并原样重试；也可通过“在 DevFlow 核对”查看该工作项是否存在。链接不包含密钥，仍需登录并有权访问；关闭或刷新页面后，应先到 DevFlow 核对，避免重复创建。

交接前修改过的工作项草稿在刷新或关闭页面时会触发浏览器的离开提示；该提示依赖浏览器支持，不能代替保存草稿。未修改草稿或内容已交接时不会仅因草稿触发此提示。

发起创建时，页面会尝试在当前浏览器标签页保存不含密钥、授权凭据和讨论正文的工作项及原讨论定位信息。刷新页面或重新登录同一 msgFlow 账号后，可从侧栏“待核对工作项”选择记录并打开 DevFlow 核对，也可返回查看原讨论中的全部选中消息；返回时重新检查会话和每条消息的权限。需要补关联时，可选择“重新交接已有工作项”，检查草稿后在 DevFlow 搜索并关联已创建的工作项；该入口需要支持此模式的新版 DevFlow 页面。旧记录仍按其保存的定位信息返回，若没有原讨论定位信息，仍可打开 DevFlow 核对；会话发送确认成功后记录自动移除，也可单独移除所选记录。该记录不能代替 DevFlow 权限检查，也不能在刷新后自动继续创建或发送；关闭标签页、更换设备、浏览器清理数据或存储不可用时可能无法恢复。 页面启动时如果 DevFlow 接入状态暂时读取失败，连接恢复后会自动重试并重新显示当前账号的核对入口。未找到工作项也不代表请求必然失败，应结合实际情况核对。

## 5. 本地验证范围

`pwsh -NoProfile -File tools/test-local-chat-mysql.ps1 -OpenGrant -PackagedTrial` 会重新构建可执行包，创建临时 MySQL 容器和三个独立测试库，验证引导、本地登录、单聊消息、引用回复及 Open API；重启 JAR 后重新登录，核对双向消息、引用关系与未过期交接授权，再删除该测试容器。该自动测试使用测试数据并通过转发协议头模拟 HTTPS；它不代替证书、实际部署或环信验收。两产品浏览器联调的验证边界见 [Open API 业务交接](../architecture/msgFlow-OpenAPI业务交接.md)。

`pwsh -NoProfile -File tools/test-local-chat-mysql.ps1 -PackagedStandalone` 单独验证不配置工作协作库、DevFlow、Identity 和外部 IM 时的本地登录、聊天、退出及重启后消息读取；它仅创建临时账号库和聊天库，不修改现有数据库。

在源码仓库中，`pwsh -NoProfile -File tools/test-browser-direct-chat.ps1 -BindAddress <本机非环回IPv4>` 可使用临时 MySQL、测试证书和四个 Chrome 会话检查单聊、群聊、成员权限及快速切换会话时的已读更新。运行需要 Docker、Chrome、Java、Maven、Node 和空闲的 19227–19230 端口；测试数据不代表实际部署或真实 IM 服务。

可使用该交接说明中的双 JAR 浏览器脚本，加上 `-BuiltDevFlowWeb` 对 DevFlow 前端先执行类型检查和构建，再预览构建产物并跑通交接；脚本使用临时数据库和测试证书，不替代实际环境验收。

增加 `-OnboardUsers` 可从空员工目录开始验证首次使用：测试以引导服务创建首位管理员，再由该管理员在页面中建立自己的员工记录、创建同事及登录账号；随后完成群聊、工作项交接和普通员工权限检查。该场景本身不经过交互式引导命令，也不代表真实员工或部署环境已开通。

另有隔离浏览器场景：三个独立浏览器会话使用临时 MySQL 和 HTTPS 测试服务，员工从通讯录查找同事、发起单聊并双向收发消息；另一员工不能读取该会话。消息接收使用页面定时同步，尚不代表环信实时推送或实际环境验收。 桌面端支持按关键词搜索当前有权查看的 msgFlow 文本消息，并从结果定位到消息上下文；结果显示期间会定时复核，点击时再次检查会话权限。当前使用 MySQL 子串查询，尚未完成大数据量性能验证，也不搜索其他产品或附件。未读提示依赖会话内消息顺序；启用时所有写入实例必须同时更新并开启该配置，不能与旧版本混用或绕过核心接口直接写消息表。 会话列表按当前成员可见的最近活动排序；新消息和新会话会在列表同步后靠前显示。

群聊浏览器场景使用四个独立账号：一位员工选择两位同事创建群聊，群成员收发消息；群主随后添加第四位员工并移除一位成员，验证加入前历史不可见、移出后不能读取，以及普通成员不能管理群成员。群管理员设置、群主交接与成员操作审计尚未完成。 群聊历史消息的发送者显示 msgFlow 员工目录姓名；员工停用后保留姓名并标记停用，目录缺少记录时显示员工编号。

查看更早消息后，可选择“返回最新消息”恢复最新消息及定时同步；如果已选择消息或打开了工作项草稿，需要先处理草稿或取消选择，以免丢失讨论上下文。发送新消息时也会保留这些选择。

切换会话或从工作项返回讨论时，未发送的文字和回复目标暂存在当前页面中，对应会话在列表中标记“草稿”；返回时重新核验会话及原消息权限，原消息不可查看时保留文字并提示。刷新、关闭页面或退出登录不会保存这些内容，浏览器离开提示也不能代替持久保存。

群聊浏览器回归另覆盖新消息到达时保留当前消息选择框的键盘焦点；这是临时测试环境的交互验证，不代表真实网络断连或环信实时服务已验收。

发送消息等待超过 15 秒时会停止等待并提示结果未确认；服务器可能已经保存消息。员工可保持原内容重试，系统沿用相同的消息编号；引用回复也沿用原回复对象。隔离 MySQL 浏览器验证覆盖消息已保存但发送响应未返回、超时重试后会话中仅出现一条消息。

页面使用浏览器的请求超时机制，避免权限复核等请求无限等待；网络恢复后继续定时复核，已选讨论在原页面保留。隔离浏览器测试模拟会话复核无响应后恢复，验证自动重新打开会话、保留选中消息并继续完成工作项交接。该测试未覆盖真实弱网或环信服务。
