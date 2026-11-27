# msgFlow

独立研发协作产品，当前为电脑端开发的首批工程基础，尚不是可使用的聊天产品。需求与原型见 [docs](docs/README.md)，模块职责见 [开发基线](docs/architecture/开发基线.md)。

## 当前实现

- `msgflow-core-api`：核心模块公开契约；`msgflow-core`：消息历史可见性规则。当前未接入真实用户、数据库或 IM。
- `msgflow-notification-api` / `msgflow-notification`：可选通知预览能力，通过核心公开契约获取当前授权可见内容，不查询核心私有表。模块默认关闭，启用时必须有核心授权实现，当前尚未实现该适配器。
- `msgflow-app`：组合根，校验基础模块及可选模块安装情况；默认只绑定本机，当前没有聊天业务接口或正式客户端。
- Maven profile `notification` 将可选实现装入应用；配置 `msgflow.modules.notification.enabled=true` 才启用，缺少核心授权实现时必须启动失败。默认包不装入该实现。

## Foundation 依赖状态

工程声明 Foundation `0.1.0-rc.12`，该版本已发布至公司 Maven releases 仓库；远端 26 个 JAR/POM 与候选包摘要一致。发布和验证记录见 [首批验证与发布状态](docs/architecture/首批验证与发布状态.md)。

候选目录和本机临时 Maven 设置仅供验证，不是生产配置。Java、Spring 和 npm 的固定版本及基础能力以实际发布契约为准。模块各自的数据表、数据库用户授权及真实隔离尚未实现或验证。

## 后续工作

完成 Identity 和 IM 的技术验证，再实现消息持久化、可信授权、频道审批、真实多端同步、电脑客户端及可选集成。不要把当前测试或静态原型当作已完成认证、消息投递、数据库权限隔离或生产安全验收。
