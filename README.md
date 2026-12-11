> 产品方向更新：msgFlow 使用自身用户、角色、权限和登录体系，独立运行；统一认证是未来可选集成，不是运行前提。旧 Identity 联调说明属于历史方案，以此原则为准。本地登录及 MySQL 存储已完成隔离环境验证，实际部署仍需验证。
> 本地业务验证：`pwsh -NoProfile -File tools/test-local-chat-mysql.ps1` 使用临时 MySQL 容器及独立账号库、聊天库，验证本地登录、员工目录、单聊及成员撤权。DevFlow 使用其本地登录和项目授权，通过 msgFlow Open API 交接讨论；跨产品浏览器测试已使用临时证书和独立 MySQL 数据完成核心流程及权限验证；实际部署与环信联调仍待验收。

# msgFlow

独立研发协作产品。电脑端核心链路已在隔离环境验证，试用部署步骤见 [msgFlow 电脑端试用部署](docs/deployment/msgFlow试用部署.md)；真实环境部署及环信联调尚未完成。需求与原型见 [docs](docs/README.md)，模块职责见 [开发基线](docs/architecture/开发基线.md)。

## 当前实现

- `msgflow-identity-api`、`msgflow-identity`：msgFlow 自有账号验证及管理契约、领域服务和独立 JDBC 存储，使用 Foundation 密码接口；账号变更与管理员角色维护具有事务审计和最后管理员保护。账号管理和 Foundation 独立 MySQL 连接池默认关闭，配置与模拟身份测试已覆盖；已有账号引导入口和隔离 MySQL 测试；实际环境部署和验收尚未完成。
- `msgflow-core-api`：核心模块公开契约；`msgflow-core`：按身份签发方、租户及当前成员检查消息访问，并提供文本消息写入、重试去重、自建员工目录、目录管理员角色和单聊。初步表结构及读写已在 H2 和隔离 MySQL 测试，未作为生产迁移发布，真实 IM 服务尚未联调。
- `msgflow-notification-api` / `msgflow-notification`：可选通知预览能力，通过核心公开契约获取当前授权可见内容，不查询核心私有表。模块默认关闭，启用时必须装配核心授权实现；当前应用尚未装配该实现。
- `msgflow-workflow-api` / `msgflow-workflow`：可选工作协作模块，基于核心授权消息生成草稿，支持交接到 DevFlow 确认创建、关联讨论及发送工作项卡片；采用 msgFlow Open API 与 DevFlow 对接；独立权限及跨产品 HTTPS 测试已覆盖，实际部署尚未验收。
- `msgflow-im-easemob-web`：可选环信 Web SDK 适配器，连接与刷新提示已接入桌面页面，并与账号映射分别完成本地模拟测试；真实环信联调尚未完成。见 [环信测试接入计划](docs/architecture/环信测试接入计划.md)。
- `msgflow-im-delivery`：可选提醒投递模块，通过核心公开契约领取任务并调用可替换传输接口；默认未安装、未启用；已提供可选轮询调度和环信适配，单聊与群聊的刷新提示仅完成本地测试，真实环信服务尚未联调。
- `msgflow-app`：组合根，校验基础模块及可选模块安装情况；默认只绑定本机，提供 msgFlow 自有登录。可显式启用初步消息读写及员工目录，但必须由部署组合提供核心专属数据源；初步桌面页面提供登录、查找同事、目录维护、单聊、群聊及工作项交接；群主可添加或移除成员，群管理员设置和群主交接尚未实现。页面采用定时同步，真实 IM 实时通信和完整客户端尚未完成。
- Maven profile `notification` 将可选实现装入应用；配置 `msgflow.modules.notification.enabled=true` 才启用，缺少核心授权实现时必须启动失败。默认包不装入该实现。
- 应用依赖 Foundation JDBC MySQL starter，部署者显式配置核心专属数据源和账户；不会自动创建表。Maven profile `workflow` 将工作协作实现装入应用；`msgflow.modules.workflow.enabled=true` 才启用，缺少核心批量授权实现时启动失败。默认包不装入该实现；启用后提供基于消息授权的草稿接口；工作项创建与关联须另行显式启用和配置；跨产品回链已在隔离测试环境验证，实际部署仍需验收。

## Foundation 依赖状态

工程声明 Foundation `0.1.0-rc.18`；该版本已发布至公司 Maven releases 仓库，远端主要 JAR/POM 与发布候选摘要一致。基础连接池能力通过固定版本 Starter 引用。

候选目录和本机临时 Maven 设置仅供验证，不是生产配置。Java、Spring 和 npm 的固定版本及基础能力以实际发布契约为准。核心消息隔离已使用临时 MySQL 实例及受限账户验证；其他模块的数据库用户隔离和真实系统联调尚未完成。

## 后续工作

优先完成可试用部署和实际环境验收，并根据使用情况完善群成员管理、实时通信和其他核心体验。Identity 是未来按需启用的可选集成。隔离数据库和测试环境的结果不能代替实际部署验收。
