# Auth 服务开发笔记

Auth 负责确认登录者的身份，并管理平台自己签发的登录凭证。对电商来说，用户离开一段时间再回来，应该能在合理的期限内继续登录。这个需求引出了短期凭证、续期、注销和跨设备封禁，也决定了 Auth 需要维护哪些状态。

## 用户、登录和凭证

| 概念 | 负责什么 |
| --- | --- |
| User 账号 | 保存账号状态、角色、手机号和个人资料。昵称、头像由 User 的资料接口提供，页面按需刷新 |
| `LoginSession` | 代表一次登录，拥有稳定的 `id`，这里称为 `loginId`。记录所属用户、签发时的角色和当前一对凭证 |
| `sessionId` | 浏览器日常访问受保护接口时出示的短期凭证。网关用它查 Redis 中的 `AccessSession` |
| `refreshToken` | 浏览器用于续期的凭证，服务端字段名为 `refreshTokenId`。一次成功续期会换掉它和 `sessionId` |

手机和电脑分别登录，Auth 会创建两个 `LoginSession`。每次登录可以独立续期和注销，使用的是同一个 User 账号。浏览器通过 Cookie 持有两张凭证，`loginId` 由 Auth 保管。[登录聚合](group-buy-market-auth-domain/src/main/java/com/github/chenzm77/auth/domain/model/aggregate/LoginSession.java) · [短期会话的 Redis 读取](../group-buy-market-gateway/internal/auth/redis.go)

最初考虑过把头像、昵称等资料都塞进 Session，利用服务端存储来实时更新。实际读链路梳理下来，网关鉴权用的是用户 ID 和角色。展示资料的页面可以按需拉取，改完头像的页面也可以直接更新自己的显示。这样每台设备的 Session 都无需维护一份资料副本。当前角色是签发时的快照，续期时通过 User 取得最新值。

短期 Session 和长期 Refresh Token 分别解决日常访问和保持登录。前者随受保护接口的请求频繁使用，过期后就失去访问权限。后者留给续期，用户离开一段时间回来仍可以恢复访问。用一个长效凭证也能保持登录，拆成两个之后，可以分别设置日常凭证的有效期和用户多久需要重新验码。

## 对外入口和服务分工

| 入口 | 行为 |
| --- | --- |
| `POST /api/auth/verify-code` | 发送短信验证码。网关按手机号做 60 秒冷却 |
| `POST /api/auth/login` | 验码、按手机号查找或创建用户、签发凭证。网关按手机号做 60 秒滑动窗口限流，最多 5 次 |
| `POST /api/auth/refresh` | 使用 Refresh Token 续期。短期 Session 过期后，浏览器仍可发起此请求 |
| `POST /api/auth/logout` | 用请求带来的凭证定位登录，撤销该次登录并清理浏览器 Cookie |
| `recordAccountBan(userId)` | 内部 Dubbo 接口。User 提交封禁后调用 Auth，将状态同步给网关鉴权 |

HTTP 路由和插件声明在 `IAuthService` 上。网关把请求转成 Dubbo 调用，刷新和注销的 Cookie 由网关提取，再通过 RPC attachment 传给 `RpcAuthContext`。登录和刷新成功时，Auth 返回用户资料和凭证 DTO，网关把凭证写成 `HttpOnly` Cookie，响应体只输出用户资料。短期 Cookie 路径是 `/`，Refresh Token Cookie 路径是 `/api/auth`，便于刷新和注销都携带它。Cookie 使用 `SameSite=Lax`，`Secure` 由部署配置决定。登录、刷新和注销声明了 `Cache-Control: no-store` 响应插件。[Auth RPC 契约](group-buy-market-auth-api/src/main/java/com/github/chenzm77/auth/api/IAuthService.java) · [RPC 上下文](group-buy-market-auth-trigger/src/main/java/com/github/chenzm77/auth/trigger/context/RpcAuthContext.java) · [网关 Cookie 适配](../group-buy-market-gateway/internal/httpapi/plugin_adapter_auth_cookies.go)

### 为什么短信登录足够

短信验码通过后，Auth 通过 `UserProfileProvider.findOrCreateByPhone` 调 User 一次。User 的 `createUserByPhone` 已经负责查找已有账号、创建新账号，以及并发创建时复用同一个账号。这样账号创建规则留在 User，Auth 拿到 `UserPrincipal` 后就可以签发登录凭证。账号创建和凭证签发各自提交。如果账号已创建但凭证签发失败，用户再次通过验码后可以复用已创建的账号。[登录用例](group-buy-market-auth-app/src/main/java/com/github/chenzm77/auth/app/session/AuthApplicationService.java) · [User 防腐适配器](group-buy-market-auth-infrastructure/src/main/java/com/github/chenzm77/auth/infrastructure/adapter/acl/UserServiceProfileProvider.java) · [User 上下文服务笔记](../group-buy-market-user/User上下文服务笔记.md)

微信、抖音这类第三方登录主要增加身份入口。OAuth 2.0 提供授权访问能力，OIDC 在此基础上用经过验证的 ID Token 表达登录身份。接入时要决定如何把平台的稳定身份映射到本地用户，以及首次登录时是创建账号还是绑定既有账号。映射到本地 `userId` 之后，凭证签发、续期和注销可以共用。当前项目用短信入口就能覆盖所需的业务，第三方绑定留到有实际接入需求时再考虑。[OIDC Core](https://openid.net/specs/openid-connect-core-1_0.html#Introduction) · [抖音授权登录](https://developer.open-douyin.com/docs/resource/zh-CN/dop/ability/opensdk/user-authorization/solution)

## 为什么要有一个稳定的登录 ID

旧版分别存短期 Session 和 Refresh Token。刷新时先读旧 Token，再调用 User，最后删除旧 Token 并写入新凭证。两个请求可以同时读到同一张旧 Token，各自生成一整套凭证。独立写入还可能让一次签发停在中间状态。

**假如只要求同一张 Refresh Token 最多成功使用一次，把检查、消费和写入合进一个 Lua 脚本就够了。** 促使我们增加 `LoginSession` 的，是刷新可能和注销一起到达：

1. 用户这次登录持有 `S0 + R0`，浏览器同时发出刷新和注销请求。
2. 刷新先执行，服务端换成 `S1 + R1`。注销请求出发时只知道 `S0 + R0`。
3. 如果服务端只按凭证 ID 存储和删除，注销即使原子执行，也只能处理旧的两个 ID。它需要知道新凭证属于同一次登录，才能撤销新的一套。

因此 Auth 用稳定的 `loginId` 标识这次登录，用 `auth:login:<loginId>` 记录它现在持有的凭证。旧凭证在索引到期前仍能定位到这条记录。如果 Refresh Token 永远固定，它可以兼任稳定标识。我们让两张凭证都轮换，所以用独立的 `loginId` 维持这个关联。这里的 Redis 主键形式属于实现选择，真正需要的是**跨轮换找到同一次登录的当前状态**。[登录聚合](group-buy-market-auth-domain/src/main/java/com/github/chenzm77/auth/domain/model/aggregate/LoginSession.java) · [注销脚本](group-buy-market-auth-infrastructure/src/main/resources/redis/auth/revoke-login.lua)

## Redis 中的记录和有效期

一次登录 `L` 签发短期凭证 `S0` 和刷新凭证 `R0` 后，会写入以下四条记录。

| Redis Key | Value | TTL |
| --- | --- | --- |
| `auth:login:L` | 完整的 `LoginSession`，包含登录 ID、用户 ID、角色及当前两张凭证 | 7 天 |
| `session:S0` | 网关直接读取的 `AccessSession`，字段为 `sessionId`、`userId`、`role` | 30 分钟 |
| `auth:login-credential:S0` | 登录 ID `L` | 30 分钟 |
| `auth:login-credential:R0` | 登录 ID `L` | 7 天 |

同一个前缀 `auth:login-credential:` 为两种凭证提供反向索引。索引只负责定位登录主记录，刷新还会核对主记录中的当前 Refresh Token。Auth 的这些登录状态持久化在 Redis，账号资料和封禁的权威状态由 User 管理。[Redis 登录仓储](group-buy-market-auth-infrastructure/src/main/java/com/github/chenzm77/auth/infrastructure/adapter/repository/RedisLoginSessionRepository.java)

每次成功续期，`L` 继续使用，主记录从此刻重新计 7 天。新会话和新索引按表里的期限重新计时，旧会话立即删除，旧索引沿原 TTL 过期。**7 天是距上次签发或续期的有效期。** 持续在期限内续期可以长期保持登录，当前实现以这个滑动期限管理登录寿命。[创建和轮换脚本](group-buy-market-auth-infrastructure/src/main/resources/redis/auth/save-login.lua)

## 刷新、注销和并发

**刷新。** Auth 按 Refresh Token 查索引，再读登录主记录并确认当前 Token 匹配。应用服务据此向 User 获取最新账号状态，聚合用同一个 `loginId` 生成一对候选凭证。提交时，Lua 重新读取主记录，检查请求带来的旧 Token 仍是当前 Token，然后删除旧短期会话并写入新记录。两次刷新都可能执行到生成候选凭证，只有先通过 Redis 检查并更新的一次会返回新凭证。脚本内部的校验和写入不会被别的 Redis 命令插入，前面的查询 User 独立执行。脚本若在执行中报错，已经执行的写入会保留，因此仓储会在提交前准备好两份 JSON。[刷新用例](group-buy-market-auth-app/src/main/java/com/github/chenzm77/auth/app/session/AuthApplicationService.java) · [轮换脚本](group-buy-market-auth-infrastructure/src/main/resources/redis/auth/save-login.lua) · [Redis Lua 文档](https://redis.io/docs/latest/develop/interact/programmability/lua-api/)

**注销。** Lua 优先用 Refresh Token 索引定位，找不到该索引时再用 Session ID 索引。找到登录后，删除登录主记录和当时的短期会话。主记录里的 Refresh Token 随之失去续期资格，网关也查不到这次登录的短期会话。索引按各自 TTL 过期，注销成功后网关清理浏览器中的两张 Cookie。[注销脚本](group-buy-market-auth-infrastructure/src/main/resources/redis/auth/revoke-login.lua) · [Cookie 清理](../group-buy-market-gateway/internal/httpapi/plugin_adapter_auth_cookies.go)

| 场景 | 结果 |
| --- | --- |
| 两个请求同时用 `R0` 刷新 | 先提交的一方把它换成 `R1`。另一方使用 `R0` 会失败 |
| 刷新先于注销 | 注销通过旧凭证的索引找到 `L`，撤销刚签发的 `S1 + R1` |
| 注销先于刷新 | 主记录已经被删除，刷新提交失败 |
| 双击登录且两次都验码通过 | User 仍是同一个账号，Auth 会建两个独立的登录。浏览器按实际处理顺序覆盖同名 Cookie，另一套服务端记录按 TTL 回收 |

轮换让已经使用过的 Refresh Token 失去续期能力，减少同一份凭证长期有效的时间。当前实现遇到旧 Token 再次刷新，只拒绝这次请求，已成功签发的一代继续有效。这里的体验代价是，Redis 已提交后如果响应丢了，浏览器还持有旧 Token，重试可能需要用户重新登录。有实际的弱网或多标签页问题时，可以再评价宽限策略。[凭证提交逻辑](group-buy-market-auth-domain/src/main/java/com/github/chenzm77/auth/domain/service/impl/AuthDomainServiceImpl.java) · [RFC 9700 的轮换与重用检测](https://datatracker.ietf.org/doc/html/rfc9700#section-4.14.2) · [Okta 的轮换宽限期](https://developer.okta.com/docs/guides/refresh-tokens/main/#grace-period-for-token-rotation)

偶发的重复登录会留下一套带 TTL 的额外记录。登录表单的提交中状态可以挡住常见的双击。服务端加锁只能限制重叠执行，要识别释放锁后到达的同一次提交，还需要幂等语义。当前登录流程允许每个独立且成功的请求建立一次登录。

## 拉黑是账号状态

只删除短期 Session，仍持有有效 Refresh Token 的用户可以再续期。注销完整的 `LoginSession` 则只结束其中一次登录，正常账号仍可再次登录。**封禁要同时覆盖已有登录以及以后发起的登录和刷新。**

User 在本地事务里写入账号封禁和 `UserBanned` 事件，提交后通过 `AccountBanSynchronizer` 同步通知 Auth。Auth 写入 `auth:banned-user:<userId>`，值为 `1`，当前标记没有 TTL。网关在鉴权时读取这条标记，一个账号的多个设备共用这个判断。登录和刷新也会通过 User 获取账号状态，领域模型看到封禁就拒绝签发。两个阶段各自提交，网关从标记落地后开始拦已有会话。如果同步失败，User 的 Outbox 会继续投递，Auth 通过 [UserBanned 消费者](group-buy-market-auth-trigger/src/main/java/com/github/chenzm77/auth/trigger/mq/UserBannedEventConsumer.java) 幂等补写。这里依赖永久封禁的业务约定，若以后开放解封，消息还需要携带状态版本，避免旧封禁覆盖新状态。[User 封禁用例](../group-buy-market-user/group-buy-market-user-app/src/main/java/com/github/chenzm77/user/app/user/UserApplicationService.java) · [Auth 封禁标记写入](group-buy-market-auth-infrastructure/src/main/java/com/github/chenzm77/auth/infrastructure/adapter/redis/RedisAccountBanWriter.java) · [网关封禁检查](../group-buy-market-gateway/internal/auth/redis.go)

## Session 和 JWT 的取舍

短期 JWT 可以承载用户 ID、角色和有效期，和服务端 Refresh Token 组合使用。网关验签后照样能按 `userId` 检查封禁标记，所以即时拉黑和用户资料更新都可以在两种方案里实现。

我们保留 Redis Session，是因为**点退出后就要撤销这次登录的短期凭证，续期时也立即淘汰旧凭证**。删除 `session:<sessionId>` 就能让网关在后续鉴权时拒绝它。采用 JWT 时，已经签发的凭证还可以由网关验签到有效期结束。若要提前收回，网关需要查每次登录或每代凭证的有效状态。[注销脚本](group-buy-market-auth-infrastructure/src/main/resources/redis/auth/revoke-login.lua) · [RFC 7009 的撤销说明](https://datatracker.ietf.org/doc/html/rfc7009#section-3)

目前网关先读 Session，再拿到用户 ID 查封禁标记，有两次串行 Redis 往返。在单节点 Redis 上，可以考虑用 Lua 把两次读取放进一次调用。要保持项目的整数精度，脚本应以字符串读取 64 位用户 ID，避免经过 Lua 浮点数再拼封禁 Key。JWT 在保留同等撤销语义时，也可以把封禁和凭证状态批量查。只凭往返次数，无法得出哪套方案更快，余下差异包括 Lua 执行和 JWT 验签的成本。[网关 Redis 实现](../group-buy-market-gateway/internal/auth/redis.go) · [Redis Lua 文档](https://redis.io/docs/latest/develop/interact/programmability/lua-api/)

## 分层和代码阅读顺序

| 模块 | 职责 |
| --- | --- |
| `api` | Dubbo 契约、DTO 和网关路由声明 |
| `trigger` | Spring Boot 启动与 RPC 入口。提取 attachment、转换入口错误、委托应用服务 |
| `app` | 编排验码、调用 User、调用登录领域服务和组装响应。定义短信、User 和封禁写入所需的接口 |
| `domain` | `LoginSession` 判断账号能否签发或续期，并生成凭证。领域服务调用 `LoginSessionRepository`，根据仓储结果决定能否交付这对凭证 |
| `infrastructure` | 通过 Dubbo 与 User 协作，接入阿里云短信，使用 Redisson 和 Lua 持久化登录、执行轮换及注销 |
| `types` | Auth 的响应码和共享常量 |

应用层负责跨上下文用例，领域服务通过仓储接口完成需要持久化确认的领域行为。比如 `LoginSession.renew()` 在内存中检查账号归属并生成候选凭证，领域服务等仓储确认轮换成功后才返回。仓储内部把创建和刷新共有的 Redis 写入放在 `saveLogin()`，具体 Key 和脚本调用写在实际使用的位置。阿里云的适配器、SDK 配置和配置属性放在 `infrastructure.adapter.acl.aliyun`，可以一起阅读。[应用服务](group-buy-market-auth-app/src/main/java/com/github/chenzm77/auth/app/session/AuthApplicationService.java) · [领域服务](group-buy-market-auth-domain/src/main/java/com/github/chenzm77/auth/domain/service/impl/AuthDomainServiceImpl.java) · [阿里云装配](group-buy-market-auth-infrastructure/src/main/java/com/github/chenzm77/auth/infrastructure/adapter/acl/aliyun/AliyunPnvsConfig.java)

阅读时可以先在 `IAuthService` 找入口，再看 `AuthServiceRpc` 如何取参数，然后顺着应用服务走到聚合与 Redis。[RPC 契约](group-buy-market-auth-api/src/main/java/com/github/chenzm77/auth/api/IAuthService.java) · [RPC 实现](group-buy-market-auth-trigger/src/main/java/com/github/chenzm77/auth/trigger/rpc/AuthServiceRpc.java)

仓储测试覆盖了同一 Token 的并发刷新、刷新后用旧凭证注销，以及先注销再刷新。网关测试覆盖 Cookie 签发与清理、同一账号所有已有会话的封禁检查。[Redis 仓储测试](group-buy-market-auth-infrastructure/src/test/java/com/github/chenzm77/auth/infrastructure/adapter/redis/RedisLoginSessionRepositoryTest.java) · [网关 Cookie 测试](../group-buy-market-gateway/internal/httpapi/postprocess_test.go) · [网关封禁测试](../group-buy-market-gateway/internal/auth/redis_test.go)

换一个项目时，仍然可以先想清楚**凭证什么时候失效、续期能成功几次、注销要撤销哪一次登录、封禁覆盖哪些请求**，再根据答案选择凭证格式和写入方式。现有的登录模型也给多设备管理留出了基础。将来要展示或主动撤销设备登录，可以在每次登录独立标识的基础上补用户到登录的索引和设备信息。
