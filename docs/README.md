# msgFlow 文档索引

> 当前能力与验证范围以 [STATUS.md](STATUS.md) 为准；各实施计划中的验证记录是当时快照，不代表当前版本。

## 需求
- [产品需求与业务规则](requirements/产品需求与业务规则.md)
- [双端详细交互与开发约定](requirements/双端详细交互与开发约定.md)
- [工作模式与 AI 方向](requirements/工作模式与AI方向.md)

## 架构（现行）
- [开发基线](architecture/开发基线.md)：模块职责与数据边界
- [可信身份与消息隔离计划](architecture/可信身份与消息隔离计划.md)
- [消息授权读取实施计划](architecture/消息授权读取实施计划.md)
- [单聊实施计划](architecture/单聊实施计划.md)
- [未读消息实施说明](architecture/未读消息实施说明.md)
- [消息引用回复](architecture/消息引用回复.md)
- [沟通业务上下文实施计划](architecture/沟通业务上下文实施计划.md)
- [msgFlow Open API 与 DevFlow 工作项交接](architecture/msgFlow-OpenAPI业务交接.md)
- [工作项结果回到讨论](architecture/工作项结果回到讨论.md)
- [环信测试接入计划](architecture/环信测试接入计划.md)，以及 [环信开发接入](环信开发接入.md)
- [首批实施计划](architecture/首批实施计划.md) / [首批验证与发布状态](architecture/首批验证与发布状态.md)
- [试用交付包](architecture/试用交付包.md)
- [桌面端前端工程化方案](architecture/桌面端前端工程化方案.md)（方案稿）

## 架构（历史方案，仅供参考）
msgFlow 已改为使用自有账号体系独立运行，统一认证只作为未来可选集成：
- [统一认证与产品身份实施计划](architecture/统一认证与产品身份实施计划.md)
- [Identity 接入实施计划](architecture/Identity接入实施计划.md)

## 部署
- [msgFlow 电脑端试用部署](deployment/msgFlow试用部署.md)
- [双产品试用接入](deployment/双产品试用接入.md)
- [双产品试点里程碑](deployment/双产品试点里程碑.md)（方案稿）

## 交互原型（静态模拟，不连接真实服务）
- [原型说明与回归脚本](prototype/README.md)：桌面端入口 `prototype/index.html`，Android 端入口 `prototype/android/index.html`
- [交互设计说明](prototype/交互设计说明.md)、[需求与原型核对](prototype/需求与原型核对.md)

## 过程记录
- `superpowers/plans/`：AI 辅助开发时的阶段计划
