# msgFlow 交互原型

产品范围、业务规则、验收场景及待决事项见 [产品需求与业务规则](../requirements/产品需求与业务规则.md)。本目录中的页面仅为静态交互原型，需求基线不代表生产功能已经实现。

新增的沟通、业务、知识与 AI 协作方向见 [工作模式与 AI 方向](../requirements/工作模式与AI方向.md)；当前暂不接真实模型。

msgFlow 使用自有登录和产品内用户权限，统一认证是未来可选能力；旧的 [统一认证实施计划](../architecture/统一认证与产品身份实施计划.md) 保留为历史记录。当前部署方式见 [电脑端试用部署](../deployment/msgFlow试用部署.md)。

双端页面、字段、状态转换、跨系统流程与待决问题见 [双端详细交互与开发约定](../requirements/双端详细交互与开发约定.md)。

独立的移动端方案：[Android 交互原型](android/index.html) 和 [Android 交互说明](android/Android交互说明.md)。桌面版和移动版均为本地模拟页面，数据不互通。

页面结构、体验路径及未模拟的边界见 [交互设计说明](交互设计说明.md)。当前入口使用 `prototype.js`；`app.js` 为上一版原型脚本，未被当前入口加载。

按功能清单逐项核对的结果、修正及剩余差距见 [需求与原型核对](需求与原型核对.md)。桌面交互由 `prototype.js`、`flows.js`、`details.js` 与 `browse.js` 共同提供；Android 交互由 `android/mobile.js`、`android/details.js` 与 `android/browse.js` 提供。

回归脚本为 `docs/prototype/tests/flows.test.js`、`docs/prototype/tests/android.test.js`、`docs/prototype/tests/details.test.js`、`docs/prototype/tests/browse.test.js` 和 `docs/prototype/tests/offline.test.js`，在仓库根目录以 Node 运行，需让 Node 能解析 `jsdom`；也可通过环境变量 `MSGFLOW_JSDOM` 指向已有的 jsdom 包目录。脚本检查的是模拟交互，不替代浏览器视觉或真实系统联调验证。

双击 `index.html` 即可在浏览器打开。内容和操作均为本地模拟，不连接 Identity、IM、DevFlow、Elite-RAG 或外部平台；刷新后恢复示例数据。窄屏可查看移动端布局。

## 本版覆盖

- 频道、单聊、消息发送、讨论和频道信息；频道成员独立维护。
- 公开频道发现与申请、搜索分类、个人通知及收藏。
- DevFlow 工作项引用、从讨论创建工作项草稿、知识引用和讨论转知识草稿。
- 频道管理：成员、项目动态订阅与外部交接设置；外部交接预览。
- 工作项和知识卡片演示权限受限状态。演示中的访问控制不代表实际安全能力。

## 设计依据和待验证项

依据 2026-11-20 “内部聊天工具”会话中已确认的产品规则：独立研发协作产品；Windows 和 Android；频道成员与项目权限独立；公开频道加入后可看历史，群聊新成员默认只看加入后消息；管理员首期不可查看私密内容；频道动态与外部交接默认关闭；离线授权默认 24 小时；各产品使用自有登录和权限，统一认证为按需增强。AI 问答和讨论摘要不属于首期。

IM 内核未定；多端客户端、公开频道历史、Identity、DevFlow、Elite-RAG、手机厂商推送和外部平台接口均需实际联调验证。原型不证明这些能力已实现。界面中的审批人、内容和项目名称均为示例。

原型尚未完整体现需求基线，审批、权限和外部平台连接等均为示意；具体缺口见交互设计说明。以需求文档为准，后续需逐项完善并验证交互。
