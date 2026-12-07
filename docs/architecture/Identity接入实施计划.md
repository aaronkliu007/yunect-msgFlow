# Identity 接入实施计划

> 2026-12-02：账号及密码由 msgFlow 管理，Identity 通过内部接口使用该能力并负责协议和令牌；msgFlow 不依赖 Platform IAM，部署采用 MySQL。新边界及实施顺序见[统一认证与产品身份实施计划](统一认证与产品身份实施计划.md)。下文所述现有 Identity 接入和模拟验证尚未实现此调整。

Identity 是身份权威，msgFlow 使用已发布 Foundation OIDC JAR 验证资源访问令牌；不读取 Identity 私有表，也不自行实现通用令牌验证。资源服务必须显式配置固定 issuer、audience 和 JWKS 地址，缺失或关闭鉴权时拒绝启动。员工上下文只从已认证的令牌提取，凭证客户端不冒充员工；Scope 和身份不自动授予频道或业务权限。

1. 先覆盖未配置、关闭鉴权和 HTTP 身份接口的匿名、员工及机器访问。
2. 组合 Foundation 资源服务器及最小本人身份接口；客户端注册和真实 issuer 由实际部署提供。
3. 用真实 RSA 签名和模拟 JWKS 验证有效令牌、错误 issuer/audience、身份令牌及错误签名，运行产品回归。
4. 实际 Identity 服务、原生客户端登录、中心撤销同步和消息授权仍需真实环境联调；不能用测试服务假称已接通。

## 部署输入和当前状态

运行时必须提供 `yun.oidc.issuer`（Identity 固定公开 Issuer）、`yun.oidc.audience`（Identity 为 msgFlow 签发的资源 Audience）、`yun.oidc.jwk-set-uri`（Identity 公钥地址）、`msgflow.identity.introspection-uri` 及服务端机密客户端的 `msgflow.identity.introspection-client-id` / `msgflow.identity.introspection-client-secret`。密钥由运行环境安全注入，不能提交或写进客户端。所有值来自实际部署与 Identity 的应用登记，不使用示例地址作为默认值；JWKS 与内省端点均须符合 Foundation OIDC 受控网络策略。默认关闭桌面会话并使用 `yun.oidc.mode=resource-server`；显式启用桌面会话时必须设置 `yun.oidc.mode=client-and-resource-server`，不匹配的组合会拒绝启动。`GET /api/identity/me` 返回已验证员工令牌中的主体和租户，不暴露令牌、会话标识或赋予频道权限。

Identity 本地验收模板使用 `http://127.0.0.1:9080`，但模板地址不证明服务正在运行、msgFlow 客户端已登记或拥有相应 Audience。Foundation 当前受控 JWKS 传输拒绝环回地址，因此不能仅填入该模板地址就完成本机联调；须准备符合受控网络要求的测试入口，或先在 Foundation 完成有边界的测试能力设计和发布。当前未找到正在运行的 Identity 验收容器；不创建共享数据库用户、管理员或客户端，也不猜测生产地址。

当前实现先验签再逐次内省，不缓存成功状态；模拟 Identity 测试覆盖会话撤销和服务不可用，但尚未连接实际 Identity，不能据此认定停用、设备退出或跨产品登出已经联调完成。原生 Windows 授权码 + PKCE、令牌安全存储和实际客户端登记同样尚未实现。

## 服务端登录会话接入方向

Foundation 补充通用的会话到资源认证桥接：仅对显式指定的应用 API 生效，取当前浏览器会话对应的授权客户端，先验证访问令牌及在线状态，再校验令牌签发方、主体和客户端与已验证的 OIDC 登录身份一致；身份不一致、缺少令牌或撤销时拒绝，身份服务不可用时失败关闭。仅在当前请求内建立资源认证，不替换或持久化浏览器会话的原登录身份。继续保留浏览器写请求 CSRF 和无效 Bearer 令牌不能回退到 Cookie 的规则。Identity 对 ID Token 使用的协议会话标识与访问令牌中的内部会话标识不同，不能直接比较两者的 `sid`；产品层仍需检查租户和访问令牌中的员工会话。

Foundation 0.1.0-rc.16 提供授权客户端管理与受控令牌刷新，msgFlow 已完成单实例服务端会话装配和模拟安全链测试；真实 Identity 客户端登记、登录流程及双产品会话绑定仍需实施和验证，不能视为员工已能登录或真实系统已接通。

电脑端首轮会话组合按单实例显式启用：使用 Foundation OIDC 登录及受控刷新，登录配置和 Redis 连接来自部署环境；服务端保存授权客户端，API 请求通过安全链转换为经在线校验的员工身份。登录会话 Cookie 需 HttpOnly、Secure 和 SameSite；本地明文测试只能显式覆盖安全 Cookie 设置。服务端会话丢失后需重新登录，多实例会话共享不在该试验组合支持范围内。此组合已支持显式装配 DevFlow 第二客户端授权，仍需真实 Identity 和 DevFlow 联调。


## 桌面会话组合的部署输入

使用 Maven profile `desktop-session` 将 Foundation 缓存组件打入应用，并显式配置以下属性；这些值必须来自实际环境，示例测试值不能作为部署凭据。

- `msgflow.desktop.session.enabled=true` 和 `yun.oidc.mode=client-and-resource-server`。
- `msgflow.desktop.oidc.client-id`、`msgflow.desktop.oidc.client-secret`：Identity 中登记的 msgFlow 机密客户端；密钥只由服务端环境注入。
- `msgflow.desktop.oidc.authorization-uri`、`msgflow.desktop.oidc.token-uri`、`msgflow.desktop.oidc.redirect-uri`、`msgflow.desktop.oidc.scopes`：分别为授权端点、令牌端点、登记的固定回调和逗号分隔的授权范围；范围必须包含 `openid`。回调必须符合 Foundation 的固定地址约束。
- `spring.data.redis.host` 或 `spring.data.redis.url`，以及实际 Redis 所需连接参数；Foundation 使用 Redis 保存一次性登录上下文。应用授权客户端当前保存在本实例的服务端会话中。
- 上述资源服务的 issuer、audience、公钥和内省配置仍然必需；部署时还须按 Foundation 受控网络策略配置实际 Identity 网络。

该组合只覆盖单实例；会话失效后需重新登录。跨实例共享会话、刷新令牌的分布式并发协调和真实 Identity 联调尚未完成。电脑端授权码测试启动 msgFlow 嵌入式 HTTP 服务，以模拟身份端点和模拟 Redis 验证 PKCE、回调建立会话、跨浏览器 state 拒绝、重放及在线撤销；该测试不代表真实 Identity、真实 Redis 或浏览器登录已联调。

电脑端提供“退出 msgFlow”，由 Foundation 安全链执行带 CSRF 校验的本地会话退出；成功后清除当前页面的聊天内容并断开实时连接，未发送消息或未完成草稿需先由员工确认。此操作不主动结束 Identity 中央会话或其他产品会话，再次登录可能复用统一身份登录。服务端模拟 HTTP 测试覆盖无 CSRF 拒绝、退出后会话失效；真实 Identity 的统一退出和环信供应商侧撤销尚未联调。

同源页面收到退出提示后暂时遮住页面并重新请求本人身份；只有服务端确认会话失效或当前身份不一致时才清除该页面内容，不能仅凭浏览器提示退出。核验超时或连接异常时保持遮罩和未发送内容，并提供重新核验；确认身份未变化后恢复页面，确认退出后清除页面内容。跨页面提示和清理依赖浏览器及网络可用性，本地浏览器测试使用模拟接口。


## DevFlow 第二客户端授权

显式设置 `msgflow.devflow.session.enabled=true` 后，需提供 `msgflow.devflow.oidc.client-id`、`msgflow.devflow.oidc.client-secret`、`msgflow.devflow.oidc.redirect-uri`、`msgflow.devflow.oidc.scopes` 和 `msgflow.devflow.audience`。客户端必须与 msgFlow 客户端分开登记，使用同一 Identity Issuer，范围包含 `openid`，固定回调路径为 `/oauth2/authorized/devflow`；授权和令牌端点沿用桌面登录配置。密钥仅由服务端环境安全注入。页面可发起连接并查询当前会话的连接状态，不接收访问令牌。

第二客户端授权不替换 msgFlow 登录；原会话和 DevFlow 令牌分别验证，调用前还比对两份访问令牌的身份与内部会话标识。msgFlow 的嵌入式 HTTP 测试使用模拟 Identity、模拟 Redis 和测试签名，完成两次授权码回调，验证原登录保留、内部会话不匹配时不连接以及匹配时连接；HTTPS 反向代理头仅用于测试回调地址。尚未完成真实 Identity 登记和实际跨系统联调。
