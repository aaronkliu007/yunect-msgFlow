# msgFlow 电脑端试用部署

这份步骤用于在已有 MySQL 8 的受控测试环境中部署独立 msgFlow。每个产品管理自己的账号和权限；Identity、Platform、环信和真实 AI 模型都不是启动前提。msgFlow 的账号、聊天和工作协作分别使用独立数据库及专用账号；不要让一个模块的账号读取其他模块的表。以下命令只生成预览或启动程序，不会自动创建目标数据库、数据库用户或执行迁移。

在 Windows 上使用试用包时，可先在包根目录执行只读检查：

```powershell
pwsh -NoProfile -File tools/check-trial-prerequisites.ps1 -MsgFlowBundle . -BindAddress 127.0.0.1
```

该命令检查交付包摘要、本机 Java、Docker、MySQL 镜像和默认端口 18443，不连接数据库、创建账号或启动产品；`127.0.0.1` 仅供本机访问。使用其他本机 IPv4 地址或端口时，按实际计划填写 `-BindAddress`、`-Ports`。检查通过不代表数据库、HTTPS、账号或实际部署已就绪。需要与 DevFlow 联调时，按 [双产品试用接入](双产品试用接入.md) 提供 DevFlow 包并运行双产品检查。

## 1. 构建和预览数据库结构

在仓库根目录运行：

```powershell
mvn -Pworkflow -pl msgflow-app -am -DskipTests package
node tools/preview-trial-schema.cjs --identity --group --open-api --read-state --replies --mentions --object-links > schema-preview.json
```

构建产物是 `msgflow-app/target/msgflow-app-0.1.0-SNAPSHOT.jar`。预览 JSON 按 `identity`、`core`、`workflow` 列出所属模块、顺序、SQL 和 SHA-256；它不会连接数据库。确认目标和授权后，由数据库管理员分别在各模块专用库按预览顺序执行对应 SQL。该预览文件可能包含完整表结构，请按环境约定保存；不要提交本地凭据。后续升级应使用经过验证的迁移流程，本试用步骤不支持对已有库重复执行初始脚本。 已部署 V8 的测试环境需要先停掉全部消息写入实例，单独预览并执行核心库 V9，再将所有实例更新为同一版本并同时启用未读配置；不要重复执行 V1–V8，也不要与旧写入实例混跑。

使用试用交付包时，也可审阅 `schema/identity.sql`、`schema/core.sql` 和 `schema/workflow.sql`。每个文件已按该模块预览中的顺序汇总，分别对应账号、聊天和工作协作的独立空库；文件生成时不会连接数据库。执行前仍需确认数据库、账号和授权，不能把三个脚本执行到同一个库或用于已有业务库的升级。

### 构建容器镜像

在仓库根目录先完成上面的 Maven 打包，再执行：

```powershell
docker build -f msgflow-app/deploy/Dockerfile -t msgflow:local msgflow-app
```

镜像使用固定摘要的 Java 21 基础镜像，以 UID/GID 10001 运行，容器内监听 `0.0.0.0:8080`。部署时按下文提供模块数据库配置，通过受控网络和 HTTPS 反向代理访问；本机调试时将端口绑定到 `127.0.0.1`。镜像不包含数据库初始化或账号引导，仍须按下文分别完成。

可对试用包执行 `pwsh -NoProfile -File tools/test-container-smoke.ps1 -Bundle <试用包目录>`，该目录须包含 `msgflow-app.jar`，本地须有 `mysql:8.0` 镜像。测试使用一次性隔离网络、空 MySQL 和只读根文件系统，检查健康状态、登录页及容器用户；结束后清理本次创建的容器、网络和镜像，不验证账号登录或业务交接。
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
| `MSGFLOW_CORE_MENTIONS_ENABLED` | 完成 V11 表结构后设为 `true`，同时开启群聊和已读状态，启用群成员提及与“@我” |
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

DevFlow 使用自身账号登录。服务端启用 `devflow.local-auth.enabled=true`、`yun.oidc.mode=off`、`devflow.authorization.mode=database`、`devflow.project.api.enabled=true` 和 `devflow.work-item.api.enabled=true`，并完成 DevFlow 自己的账号、租户和项目初始化。另配置 `devflow.msgflow.open-api.enabled=true`、`devflow.msgflow.open-api.origin=<msgFlow的HTTPS地址>`、`devflow.msgflow.open-api.key=<原始密钥>`；内网地址还需配置 `devflow.msgflow.open-api.networks`。DevFlow 前端**构建时**设置 `VITE_LOCAL_AUTH=true` 才显示本地登录界面，并在 DevFlow 服务端运行时设置 `devflow.msgflow.public-origin` 为员工浏览器可访问的 msgFlow HTTPS 根地址，以显示返回讨论入口；该公开地址可与服务端调用 Open API 的地址不同，修改公开地址不需要重新构建前端。工作项返回讨论支持该服务端地址；当前需求详情的返回入口仍在前端构建时读取 `VITE_MSGFLOW_ORIGIN`，需设为员工浏览器访问 msgFlow 的 HTTPS 根地址后构建 DevFlow 页面。DevFlow 当前本地认证与 OIDC 不能同时启用，本次试用不需要 Identity。

DevFlow 的首次本地账号和租户初始化及其共享测试库限制见 DevFlow 仓库 `docs/integrations/devflow-open-api.md`；跨产品测试不代表其分库试点或正式部署已经验收。接入使用可信证书和 HTTPS；若通过反向代理终止 TLS，应用必须只接受可信代理的转发信息。

### 在聊天中直接创建工作项

完成上述双方交接配置后，如需在 msgFlow 中直接选择 DevFlow 项目并创建工作项，还需在 msgFlow 进程中设置：

| 环境变量 | 作用 |
| --- | --- |
| `MSGFLOW_DEVFLOW_APIKEY_ENABLED` | 设为 `true`，启用使用员工本人 DevFlow API Key 的查询与创建入口 |
| `MSGFLOW_DEVFLOW_ORIGIN` | msgFlow 服务端访问 DevFlow API 的 HTTPS 根地址 |
| `MSGFLOW_DEVFLOW_WEB_ORIGIN` | 员工浏览器访问 DevFlow 的 HTTPS 根地址，可与服务端地址不同 |
| `MSGFLOW_DEVFLOW_NETWORKS` | DevFlow 使用内网地址时，配置允许访问的目标 CIDR 网段；按实际网络最小范围填写 |

服务端地址和浏览器地址均应使用受信证书，不带路径、查询参数或片段。msgFlow 服务器需要能访问 DevFlow API；DevFlow 仍需通过前述 msgFlow Open API 完成讨论关联。该入口默认关闭，不影响 msgFlow 独立登录和聊天。如需从讨论创建或关联 DevFlow 需求，还须先审阅并部署工作协作库 V6，然后设置 `MSGFLOW_MODULES_WORKFLOW_OBJECT_LINKS_ENABLED=true`；它独立于工作项交接开关。

员工先在自己的 DevFlow 账号中创建 API Key，至少授予 `work-items:read` 和 `work-items:write`，并确保本人对目标项目拥有查看、创建和更新工作项的权限。创建密钥和项目授权的方法见 DevFlow 的 `docs/integrations/devflow-open-api.md`。不要使用管理员密钥代替其他员工；密钥仅在当前弹窗输入，不放入聊天消息或链接。

在 msgFlow 中选择讨论消息，生成草稿并点击“交接至 DevFlow”，再选择“直接创建工作项”；输入本人密钥，选择租户和有权限的项目，填写标题及类型后创建。创建并关联成功后，系统将工作项入口发送到原会话；发送结果未确认时可单独重试发送，不重新创建工作项。会话成员打开链接时，DevFlow 仍会检查其各自的项目权限。若创建结果未确认，保留页面并原样重试；也可通过“在 DevFlow 核对”查看该工作项是否存在。链接不包含密钥，仍需登录并有权访问；关闭或刷新页面后，应先到 DevFlow 核对，避免重复创建。

尚未发起交接的工作项草稿按账号和会话暂存在当前浏览器标签页，切换会话或刷新后重新打开会话时，先核验原讨论权限再恢复；来源核验暂时失败或返回含义不明的 403 时保留草稿并提示，恢复后可重新打开会话重试；草稿正文保存在浏览器标签页存储中，请在可信设备使用。关闭标签页或清理浏览器数据可能丢失草稿，正常退出登录时清除；存储不可用时只保留当前页面。交接发送期间及结果未确认时，当前标签页保存原请求、讨论内容及短期交接凭据；刷新后重新打开会话并核验原消息权限，可以原样重试。交接确认成功后，会先清除该请求，再显示创建入口；如果无法确认清除，需恢复浏览器存储后重试。正常退出登录时清除；浏览器存储异常时清除可能失败，请在可信设备使用。交接时如接口提示原讨论不可用，页面会先隐藏内容并重新核验会话及所选消息；确认失去访问后不再展示原讨论，暂时无法核验时保留原请求并等待重试。交接授权有效期为 15 分钟，过期后需关闭草稿并重新整理。复制浏览器标签页可能同时复制待重试状态。相同交接通过 msgFlow 在同一 DevFlow 项目直接创建时使用同一工作项标识；内容不一致会发生冲突。不同项目、在 DevFlow 页面创建或重新发起的交接不在此去重范围内，请先核对已有工作项。直接创建需求前会清除已保存副本，避免重复创建；刷新或关闭页面时浏览器可能显示离开提示。

发起创建时，页面会在当前浏览器保存工作项和原讨论的定位信息，不保存讨论正文、API Key 或授权凭据。关闭标签页后，在同一浏览器配置中以相同身份、租户和账号登录，并连接相同 DevFlow 地址，仍可从侧栏“待核对工作项”打开 DevFlow 核对或返回原讨论。查看讨论和工作项时，两端分别重新检查当前权限。需要补关联时，选择“重新交接已有工作项”，在 DevFlow 搜索并关联已创建的工作项；成功发送到会话后记录自动移除，也可手动移除。核对入口不会自动继续创建或发送；未找到工作项不代表请求必然失败，应先核对，避免重复创建。

如果浏览器持久存储不可用，页面会提示并退回当前标签页保存，关闭标签页后可能无法恢复；清除浏览器数据、更换浏览器配置或设备也会丢失入口。定位信息保存在本机浏览器中，请在可信设备上使用。旧版本未记录身份签发方的待核对记录不会自动归属或显示，原记录不会被删除；升级前已有未确认操作时，请先到 DevFlow 核对已有工作项，避免重复创建。需求交接的恢复记录仍保存在当前标签页。页面启动时如果 DevFlow 接入状态暂时读取失败，连接恢复后会自动重试。

## 5. 本地验证范围

源码仓库中先完成 `-Pworkflow` 打包后，可运行 `pwsh -NoProfile -File tools/test-container-business.ps1`。该测试构建临时非 root 镜像，连接隔离网络中的三个独立 MySQL 测试库，验证登录、消息、讨论授权、数据库账号隔离和重启恢复，并在结束后清理本次创建的镜像、容器和网络。它不连接实际业务库，也不替代双产品或实际部署验收。 双产品验证可在源码仓库运行 `tools/test-container-cross-product.ps1`，指定 DevFlow 源码仓库、已构建的 DevFlow JAR 和前端目录及本机测试地址；它使用临时 HTTPS 证书、独立测试库和浏览器，以容器运行 msgFlow。 加 `-MsgFlowBundle <试用包目录>` 会先校验包内程序和三个模块 SQL 的摘要与本次运行程序一致，再直接用包内 SQL 初始化临时测试库；测试前后重新校验，仍不会连接实际业务库。指定已有前端产物时，测试不重新检查当前 DevFlow 前端源码。
```powershell
pwsh -NoProfile -File tools/test-container-cross-product.ps1 `
  -DevFlowRepository <DevFlow源码目录> -DevFlowJar <已构建DevFlow的JAR> `
  -DevFlowWeb <已构建前端目录> -BindAddress <本机非环回IPv4>
```

`pwsh -NoProfile -File tools/test-local-chat-mysql.ps1 -OpenGrant -PackagedTrial` 会重新构建可执行包，创建临时 MySQL 容器和三个独立测试库，验证引导、本地登录、单聊消息、引用回复及 Open API；重启 JAR 后重新登录，核对双向消息、引用关系与未过期交接授权，再删除该测试容器。该自动测试使用测试数据并通过转发协议头模拟 HTTPS；它不代替证书、实际部署或环信验收。两产品浏览器联调的验证边界见 [Open API 业务交接](../architecture/msgFlow-OpenAPI业务交接.md)。

`pwsh -NoProfile -File tools/test-local-chat-mysql.ps1 -PackagedStandalone` 单独验证不配置工作协作库、DevFlow、Identity 和外部 IM 时的本地登录、聊天、退出及重启后消息读取；它仅创建临时账号库和聊天库，不修改现有数据库。

在源码仓库中，`pwsh -NoProfile -File tools/test-browser-direct-chat.ps1 -BindAddress <本机非环回IPv4>` 可使用临时 MySQL、测试证书和四个 Chrome 会话检查单聊、群聊、成员权限及快速切换会话时的已读更新。运行需要 Docker、Chrome、Java、Maven、Node 和空闲的 19227–19230 端口；测试数据不代表实际部署或真实 IM 服务。

可使用该交接说明中的双 JAR 浏览器脚本，加上 `-BuiltDevFlowWeb` 对 DevFlow 前端先执行类型检查和构建，再预览构建产物并跑通交接；脚本使用临时数据库和测试证书，不替代实际环境验收。

增加 `-OnboardUsers` 可从空员工目录开始验证首次使用：测试以引导服务创建首位管理员，再由该管理员在页面中建立自己的员工记录、创建同事及登录账号；随后完成群聊、工作项交接和普通员工权限检查。该场景本身不经过交互式引导命令，也不代表真实员工或部署环境已开通。

另有隔离浏览器场景：三个独立浏览器会话使用临时 MySQL 和 HTTPS 测试服务，员工从通讯录查找同事、发起单聊并双向收发消息；另一员工不能读取该会话。消息接收使用页面定时同步，尚不代表环信实时推送或实际环境验收。 桌面端支持按关键词搜索当前有权查看的 msgFlow 文本消息，并从结果定位到消息上下文；整理工作项时搜索会先在当前标签页保存草稿，查看后可返回草稿，恢复前重新核验原讨论权限；浏览器存储不可用时保留当前编辑页面并提示。结果显示期间会定时复核，点击时再次检查会话权限。当前使用 MySQL 子串查询，尚未完成大数据量性能验证，也不搜索其他产品或附件。未读提示依赖会话内消息顺序；启用时所有写入实例必须同时更新并开启该配置，不能与旧版本混用或绕过核心接口直接写消息表。 会话列表按当前成员可见的最近活动排序；新消息和新会话会在列表同步后靠前显示。

读取多页会话时，客户端会复核已读取页面及分页边界；若同步期间排序发生变化，最多重新读取一次。连续变化仍可能使本次结果暂时不完整，后续同步会再次核验；会话数量很大时的性能尚未验收。

群聊浏览器场景使用四个独立账号：一位员工选择两位同事创建群聊，群成员收发消息；群主随后添加第四位员工并移除一位成员，验证加入前历史不可见、移出后不能读取，以及普通成员不能管理群成员。群管理员设置与成员操作审计尚未完成。 群聊历史消息的发送者显示 msgFlow 员工目录姓名；员工停用后保留姓名并标记停用，目录缺少记录时显示员工编号。

查看更早消息后，可选择“返回最新消息”恢复最新消息及定时同步；如果已选择消息或打开了工作项草稿，需要先处理草稿或取消选择，以免丢失讨论上下文。发送新消息时也会保留这些选择。在最新消息视图中选择消息或编辑工作项草稿期间，同事发来的新消息继续增量显示，不会自动加入工作项；当前每次最多同步 50 条，更多消息在后续同步中继续加载。

切换会话或从工作项返回讨论时，未发送的文字、回复目标和提及成员按账号与会话暂存在当前浏览器标签页中，对应会话在列表中标记“草稿”；刷新后登录同一账号并重新打开会话时，会先核验会话及原消息权限。浏览器标签页存储不可用时仅在当前页面保留；关闭标签页或清理浏览器数据可能清除草稿；正常退出登录时清除，浏览器存储异常时清除也可能失败。草稿正文会保存在该标签页的浏览器存储中，请在可信设备使用。发送结果未确认的消息不会恢复成未发送草稿，应使用待核对入口避免重复发送。

群聊浏览器回归另覆盖新消息到达时保留当前消息选择框的键盘焦点；这是临时测试环境的交互验证，不代表真实网络断连或环信实时服务已验收。

发送消息结果未确认时，页面保存不含消息正文或凭据的定位信息。同一浏览器配置中以相同身份签发方、租户和账号登录，即使关闭原标签页，也可从“待核对发送”查询消息；查看时服务端仍会检查当前会话和消息权限。持久存储不可用时会提示退回当前标签页；清理浏览器数据或更换浏览器配置、设备后可能无法恢复。旧版本缺少身份签发方的核对记录不会自动归属或显示，原记录保留；应在会话中检查已有消息，避免重复发送。核对时未找到消息也可能是权限变化，不能据此断定未发送。

发送消息等待超过 15 秒时会停止等待并提示结果未确认；服务器可能已经保存消息。员工可保持原内容重试，系统沿用相同的消息编号；引用回复也沿用原回复对象。隔离 MySQL 浏览器验证覆盖消息已保存但发送响应未返回、超时重试后会话中仅出现一条消息。

页面使用浏览器的请求超时机制，避免权限复核等请求无限等待；网络恢复后继续定时复核，已选讨论在原页面保留。隔离浏览器测试模拟会话复核无响应后恢复，验证自动重新打开会话、保留选中消息并继续完成工作项交接。该测试未覆盖真实弱网或环信服务。

群聊可通过“@成员”选择具体成员，并在“@我”查看提及和跳转原消息。消息与提及对象同时保存；发送未确认时可原样重试。提醒按当前成员身份、员工状态和可见历史过滤，移出群聊后不再可见；会话阅读位置决定提醒是否已读。当前不支持 @所有人；采用页面定时同步，真实环信实时投递尚未验收。升级时先审阅并执行核心库 V11，所有写入实例升级后统一开启该能力，勿与旧版本或未开启该能力的写入实例混用。
