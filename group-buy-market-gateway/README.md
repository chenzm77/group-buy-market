# Group Buy Market Gateway

> 已接入 schema 2 的版本化契约：多版本共存、动态订阅、显式默认版本切换与回切。已支持指定用户和稳定比例灰度，规则在同一份 traffic 中维护。新环境需在流量配置中明确启用服务，见 [版本契约与切换说明](../deploy/nacos/GATEWAY-API.md)。

拼团电商系统的 Go 网关项目。当前实现 `net/http` 接入、Nacos 配置/路由订阅、Dubbo-go 泛化调用和接口引用复用，以及 **Session 身份识别、权限前处理和三个操作的业务限流规则**。HTTP 层支持 GET 查询参数、非 GET JSON 请求体和支付宝通知表单，已接入公共异常映射、登录/刷新 Cookie 签发、退出 Cookie 清理和支付通知纯文本响应。已接入 OTel、Prometheus 和带链路关联的 JSON/ES 日志；真实部署联调仍待完成，不能把本地测试视为公网安全验收。

## 目录结构

```text
group-buy-market-gateway/
├── go.mod / go.sum        # 依赖与校验信息
├── configs/bootstrap.yaml # 本地 Nacos 坐标和导入清单
├── cmd/gateway/           # 组装组件、共享 Redis 连接池、启动、退出
├── internal/config/      # YAML 合并、环境变量解析、配置结构体
├── internal/nacos/       # Nacos SDK 的薄封装：读取、监听、取消、关闭
├── internal/route/       # Catalog/Manifest/Traffic、版本路由表、订阅同步
├── internal/auth/        # Session JSON、四种身份访问要求、请求身份 Caller
├── internal/ratelimit/   # 规则模型、准入判断、Redis Lua（不绑定具体 RPC 接口）
├── internal/rpc/         # Dubbo SDK、泛化调用、引用缓存、身份 attachment 适配
├── internal/telemetry/   # OTel SDK、HTTP 埋点、OTLP 导出、独立 Metrics 监听器
├── internal/logging/     # slog JSON、Context 关联、有界 ES 异步批量投递
├── internal/httpapi/     # 固定主流程、接口处理方案装配、HTTP 参数与响应适配
├── .gitignore
└── README.md
```

## 先从哪里读代码

1. `httpapi/handler.go`：请求主流程。查一次路由、选一次处理方案，然后顺序执行鉴权、专用前处理、参数解析、限流、RPC、响应准备。没有可任意重排的 Filter 链。
2. `httpapi/behavior.go`：处理方案的定义、装配、查找与失败出口。某个 RPC 方法需要什么前处理、参数解析、成功/失败响应、限流规则和缓存策略，都在这里看。
3. `httpapi/request_auth.go`、`request.go`、`ratelimit.go`：通用阶段；不再各自识别 Auth 或支付宝方法。
4. `httpapi/auth.go`、`alipay.go`：按特殊接口聚拢的 HTTP 适配，不负责挑选自己。Auth 的凭证提取与 Cookie 响应放在一起；支付宝的表单解析与纯文本响应放在一起。
5. `httpapi/errors.go`、`response.go`：前者分类失败，后者准备普通 JSON 并统一写回。阶段返回 `requestFailure`，成功适配返回 `response`；它们只是网关内部的数据，不改变 RPC 返回类型，也不会作为 Result 包装发给前端。
6. `cmd/gateway/http.go`：仅 HTTP 服务启动、等待和优雅退出，不包含业务流程。

### 新增接口怎么扩展

- **普通接口**：继续通过 Java 注解发布路由，不需要在 Go 的装配表登记。
- **特殊接口**：在 `httpapi` 包增加适配函数，在 `specialBehaviors` 中显式登记完整的参数解析、成功响应和失败响应函数；沿用普通处理时也写明 `requestArguments`、`jsonResponse` 或 `jsonFailureResponse`。凭证补充和限流规则可省略，不配置限流就不查询限流 Redis。方案表的 `forRoute` 直接返回已登记方案，未登记的普通接口统一使用默认方案。
- **新增限流绑定**：在同一处理方案中填写 `ratelimit.Rule`，额度主体用 `Phone` / `User` 明确表达，算法和次数独立。规则名和 Redis key 格式沿用旧值，本次架构整理不重置额度。
- **新增媒体格式**：参数函数仍返回 `[]any`；媒体类型不符可返回 `contentTypeError`，由通用分类器映射 415，不需要再修改主流程。
- 所有阶段的失败都走所选方案的失败响应函数，`Retry-After` 等头由统一出口合并。即使以后给纯文本回调加限流，也不会突然变成 JSON 错误。
- 处理方案按 RPC 接口名 + 方法名绑定，与 URL 别名无关，各版本路由契约独立；专用 Cookie、表单和限流适配仍假定对应 RPC 方法维持现有 HTTP 语义。如果某版改变专用接口的凭证、响应字段或媒体格式，应显式扩展绑定身份和适配函数。
- 装配表在 Handler 创建时构造，运行期间只读。适配函数为每次请求创建自己的结果和响应头，不能把用户数据、Cookie 或可变响应缓存在共享方案中。

`auth.Caller` 在主流程中是普通结构体，限流直接读取其整数 UserID。进入 RPC 时通过类型安全的 Context 值传递，`rpc/caller.go` 才把它转换成 Dubbo attachment；HTTP 业务流程不依赖 SDK 的 Context key 或字符串字段。SessionID/RefreshToken 可以是待撤销的原始凭证，不能据此认定用户已登录。

以上扩展范围仍是“单次 HTTP 请求 -> 单次 Dubbo 调用 -> 完整 HTTP 响应”。不在这套流程里强行支持文件流、SSE、WebSocket 或多协议调用平台。

## 配置从哪里来

本地 `configs/bootstrap.yaml` 只保存引导信息。默认使用：

- Nacos 地址 `127.0.0.1:8848`，Namespace ID `group-buy-market-dev`，Group `GROUP_BUY_MARKET`。
- `imports` 当前只加载 `group-buy-market-gateway.yaml`，HTTP、Redis、Dubbo 配置都在这一份文件中；后续需要扩展配置时仍可按顺序追加，后面的同名字段覆盖前面的，映射递归合并，列表整体替换。
- `gateway-catalog-data-id` 指向 `group-buy-market-gateway-catalog.json`，各服务版本的清单 DataId 从目录发现。
- `gateway-traffic-data-id` 指向 `group-buy-market-gateway-traffic.json`，显式指定各服务的 `defaultVersion`，独立热更新。

支持 `${ENV}`、`${ENV:default}`、嵌套默认值。它们表示环境变量，不实现 Spring 属性引用或表达式引擎。网关主配置使用 `server`、`redis`、`dubbo` 节点，不导入或适配 Java 公共 Redis 文件；Redis 的环境变量名称、默认值保持一致。网关与 Auth 必须连接同一个 Redis database；启动时创建共享连接池并 PING，失败则停止启动。Java 服务的公共 Redis 配置不变，网关也不导入 MyBatis 等用不到的 Java 配置。

普通配置只在启动时读取，修改后重启网关。接口目录、各版契约和默认/灰度规则动态监听，与普通配置生命周期分开。新建的远端主配置位于 `deploy/nacos/configs/services/group-buy-market-gateway.yaml`，现有初始化器会按文件名导入，不需要修改脚本。

## 路由是怎么形成的

`route/synchronizer.go` 中的 `Synchronizer` 从配置中心读取并同步路由；`route/router.go` 中的 `Router` 持有生效快照并提供查询入口。一次请求先调用 `Router.Match` 得到固定了服务快照的 `VersionSelector`，再调用 `Select(userID)` 得到包含服务名、版本和具体路由的 `ResolvedRoute`。

入口装配时，各接口与实际组件的对应关系如下：

| 使用方需要的接口 | 实际实现 | 职责 |
| --- | --- | --- |
| `httpapi.RouteMatcher` | `route.Router` | 根据 HTTP 方法和路径定位服务，返回版本选择器 |
| `route.VersionSelector` | `serviceVersionSelector`（route 包内部） | 按身份和流量规则选版，取得对应路由 |
| `httpapi.RPCInvoker` | `rpc.Client` | 执行 Dubbo 泛化调用 |
| `route.ConfigSource` | `nacos.ConfigClient` | 读取配置并订阅变更 |
| `config.Source` | `nacos.ConfigClient` | 启动时读取普通配置 |
| `auth.SessionStore` | `auth.RedisSessionStore` | 读取登录 Session |
| `ratelimit.Store` | `ratelimit.RedisStore` | 原子申请限流名额 |

HTTP 处理器分别用 `router`、`rpcClient`、`authenticator`、`limiter` 保存这些共享组件，持有的 `routeBehaviors` 方案表自行负责查找与默认方案。特殊接口的处理方案使用 `prepareCaller`、`parseArguments`、`buildSuccessResponse`、`buildFailureResponse` 表达阶段动作，`rateLimitRule` 保存限流规则。

```text
Catalog → 各服务版本的 Manifest → 路径归属表 + 各版本独立路由表
Traffic → 每个服务的默认版本、可选灰度规则
请求：HTTP 方法 + 路径 → 固定服务快照 → 按需识别用户 → 选版本 → 该版完整 Route
```

`route/model.go` 对齐 Java 的 schema 2 契约，`serviceVersion` 同时标识服务与契约，且必须等于每条 Route 的 `dubboVersion`。`route/traffic.go` 表达默认版本、可选灰度规则，以及指定用户优先、SHA-256 稳定分桶的选版算法。Nacos Group 与路由内的 Dubbo group 不是一回事。

`Synchronizer` 对 catalog、traffic 和版本契约先监听再读取；回调只发变化通知，单个更新流程重新读取当前配置。请求只查本机 Map，不访问 Nacos。

- 同一服务的不同版本允许路径重复，分别保存完整契约；不同服务占用相同 HTTP 方法 + 路径则拒绝更新。
- catalog 登记仅使版本可被发现，不自动启用流量。未设置默认版本的服务不暴露接口；不猜最高版本。
- 选中版本缺接口返回 404，不借用另一版的权限、参数或调用信息。同版本内容变化拒绝，改接口需发布新版本。
- 全部契约、路径归属和默认/灰度版本引用校验成功后，一次性切换只读快照。`Router.Match` 固定本次服务和规则，查询身份后再调用 `Select(userID)` 选版；身份查询期间的热更新不影响本次请求。后续鉴权、参数绑定和 RPC 沿用选中的 Route。
- 默认或灰度版本指向未加载契约、读取失败、配置非法或冲突时，整次更新不生效，保留旧快照并每 5 秒重试。首次加载无旧表可保留则停止启动。
- `dataIds: []` 与 `services: {}` 是合法的初始空配置，允许业务服务稍后登记；已经登记也仍需显式设置默认版本。删除配置或空文本不是清空命令。
- 默认版本切换可热更新，回切同理；删除版本前先撤销对它的默认和灰度引用。新表生效后才取消移除版本的订阅。
- SDK 的普通磁盘快照回退仍关闭；退出取消监听并关闭客户端。请求日志与 Trace 带选中的服务名、服务版本。

默认/灰度配置示例、分桶协议、启用和回切步骤见 [网关契约说明](../deploy/nacos/GATEWAY-API.md#默认版本灰度配置与请求流程)。现有仅 defaultVersion 的 traffic schema 1 保持有效；先升级所有网关实例，再添加 canary。

实例发现与负载均衡交给 Dubbo-go；这些 JSON 不保存实例 IP。HTTP 查不到路由返回 **404**，已注册接口先执行访问要求校验再调用 RPC。Auth 的 login/refresh/logout 和 Payment 的 handleAlipayNotify 已解除原先的 **501** 保护，按正常流水线执行；refresh 缺少凭证仍先返回 **401**。专用前后处理均按 RPC 接口名/方法名识别，换 HTTP 路径不会失效。

## 身份与权限前处理

主线：`匹配服务并固定快照 → 灰度需要时识别 Session → 选版/查 Route → 按选中版本鉴权 → 专用凭证提取 → 参数转换 → 业务限流 → RPC → 准备响应 → 统一写回`。`httpapi/request_auth.go` 负责请求身份识别、结果复用与访问权限检查；`httpapi/auth.go` 提供 Auth 专用凭证提取；`auth/session.go` 负责身份准入判断；`auth/redis.go` 负责读取 Session。身份与限流是独立阶段，不重写后端业务。

| access | 身份处理 |
| --- | --- |
| PUBLIC | 鉴权不要求身份，业务 RPC 不携带已识别身份；有生效的灰度规则时可为选版查询 Session |
| OPTIONAL_LOGIN | 无凭证或已过期按匿名；有效 Session 则透传身份 |
| LOGIN | 必须有有效 Session，否则 401；USER、ADMIN 均可 |
| ADMIN | 必须登录，且 role=ADMIN；未登录 401，角色不符 403 |

认证只读取 Cookie `sessionId`，对应 Redis key `session:<sessionId>`。查询结果中取 `sessionId/userId/phone/role`，先保存为有类型的 Caller，进入 RPC 时再写成 `x-gbm-session-id`、`x-gbm-user-id`、`x-gbm-phone`、`x-gbm-role` 的 Dubbo attachment；不相信 HTTP 自报的身份 Header。每请求创建独立 Map，不把用户身份放进共享 GenericService。没有本地 Session 缓存，不修改或续期 Redis TTL。连接池上限 32，查询期限 1 秒，不额外重试。

`requestAuth` 为每个请求复用一次 Session 查询的结果，选入灰度也必须满足该版本的 LOGIN/ADMIN 权限。有生效灰度时，缺失或过期 Session 使用默认版本；100% 只覆盖有效登录用户，全量发布需要修改 defaultVersion。灰度响应禁止缓存并标记 Vary: Cookie。

Session 已过期与基础设施故障分开：Redis 查询失败、JSON 损坏、身份字段缺失/不匹配均返回 **503**，包括 OPTIONAL_LOGIN，不悄悄变成匿名访问。同名凭证 Cookie 或超长凭证返回 **400**。不记录 Cookie、Session JSON 或刷新令牌。

专用前处理与 access 独立，按 RPC 接口名/方法名选择：

- login：没有额外身份前处理，手机号/验证码仍由 JSON 参数转换交给 Auth。
- refresh：只提取 `refreshToken` Cookie 放入 `x-gbm-refresh-token`，不要求 Session 有效；凭证有效性由 Auth 校验。
- logout：提取携带的 `sessionId`、`refreshToken`，作为待撤销凭证交给 Auth，不把凭证存在当作认证成功。
- 普通业务请求即使带了 refreshToken，也不向下游传递它。

Auth 的 `AuthSessionRepositoryImpl` 为 Session 单独指定 [TypedJsonJacksonCodec](https://raw.githubusercontent.com/redisson/redisson/redisson-3.52.0/redisson/src/main/java/org/redisson/codec/TypedJsonJacksonCodec.java)，写普通 JSON、不带 Java 类型标记；原 key 与 TTL 不变，刷新令牌等其他 Redis 数据仍沿用原 codec。Go 用 int64 接 userId，避免大整数经过 float64 丢精度。Redis 客户端固定使用 [go-redis v9.23.0](https://github.com/redis/go-redis/releases/tag/v9.23.0)。

**部署注意：**旧 Kryo Session 不会自动迁移为 JSON。开发环境切换后需重新登录创建新 Session，或等待旧 Session 到期；访问旧二进制数据会被识别为存储格式故障，不是 401。本次没有删除 Redis 中的数据。先更新网关和 Auth，再发布 Goods；商品详情的访问要求为 OPTIONAL_LOGIN。其他服务的访问要求不变。

这不是完整公网安全方案：资源归属仍由业务服务校验，后端 RPC/Redis 应限制内网访问；Cookie 安全属性已设置，但跨站请求防护、CORS 和前后端部署方式仍需结合真实环境验收。

## 业务限流

只做三个业务操作的请求准入，不增加 IP 规则、黑名单、封号或按结果统计的风控。初始规则与接口绑定集中在 `internal/httpapi/behavior.go`，`internal/ratelimit/rules.go` 只定义规则模型：

| 操作 | 主体 | 显式算法 | 规则 |
| --- | --- | --- | --- |
| IAuthService.sendVerifyCode | DTO 的 phone | Cooldown | 两次获准请求间隔至少 60 秒 |
| IAuthService.login | DTO 的 phone | SlidingWindow | 任意 60 秒最多获准 5 次 |
| IOrderService.createOrder | Session 确认的 userId | SlidingWindow | 任意 10 秒最多获准 3 次 |

按 RPC 接口名 + 方法名选择规则，不按 HTTP 路径创建独立额度；同一操作换 URL 别名、不同网关实例、同一用户换 Session，都不能多领一份额度。不同操作、手机号或 userId 相互独立。未匹配规则的接口不查询限流 Redis。

- `limiter.go` 复用解析好的参数 Map，手机号严格对齐 Auth 的 11 位大陆手机号字符串格式；不重复读取 Body，不把手机号存在当作已认证身份。下单只能用前处理建立的可信 userId，不信任请求体/Header 自报身份，不再次查询 Session。
- `cooldown.lua` 用 `SET NX PX` 原子设置冷却标记，同时返回拒绝时的剩余 TTL；拒绝不会延长冷却时间。
- `sliding_window.lua` 使用 ZSET 保存获准请求，原子完成清理过期记录、计数、判断和加入本次记录。使用 Redis 时间和随机唯一 member；同一毫秒的并发请求不互相覆盖。每次放行设置 TTL，拒绝不新增记录、不刷新 TTL。
- `redis.go` 根据规则的 `algorithm` 选择脚本，不再根据 `limit == 1` 猜算法。Cooldown 要求 limit 为 1；SlidingWindow 支持任意正次数，包括 1。未知算法/非法组合拒绝执行，不会默默回退。用 `go:embed` 把脚本编入二进制；无需手工初始化 Redis key，也无需部署独立 Lua 文件。SDK 使用 EVALSHA，脚本缓存丢失时回退 EVAL。Redis 账号需允许对应脚本及脚本内命令。
- `server/ratelimit.go` 把额度不足转换为 **429 / BUSINESS_RATE_LIMITED**，附带向上取整秒数的 `Retry-After`。限流 Redis 故障返回 **503 / RATE_LIMIT_UNAVAILABLE**，不冒充 429，也不默默放行。手机号格式错误返回 400，缺少下单可信身份返回 401。

共享 key 前缀是 `gbm:gateway:ratelimit:`，逻辑 key 由操作和主体组成，RedisStore 统一追加算法后缀。完整示例：`gbm:gateway:ratelimit:sms:phone:<手机号>:cooldown`、`gbm:gateway:ratelimit:login:phone:<手机号>:sliding-window`。冷却使用 String，滑动窗口使用 ZSET，显式切换算法不复用同一个物理 key；只修改滑动窗口次数不会因为从 1 改到多次而改变存储类型。

**历史 key 升级注意：**此前引入算法后缀时，旧版无后缀记录不迁移、不删除，按原 TTL 自然过期，新 key 首次请求使用新额度。本次架构整理不改变 key 或算法，没有这次额度重置。以后更换算法也使用其独立的额度，不是无损继承历史。切换时应统一更新网关实例，避免新旧 key 规则并行提供两份额度；如果要求严格连续限流，应安排停止接入并等待旧窗口结束后切换，不把后缀隔离当成数据迁移。

这些 key 与 `session:` 分开，不修改 Session。`cmd/gateway/redis.go` 创建同一个有界连接池供两个功能使用，数据库沿用现有网关 Redis 配置；每次操作期限 1 秒，不自动重试。日志与 HTTP 错误不输出原始 Redis 错误、手机号、凭证或 key。

额度统计的是**获准进入后续链路的请求**，不是短信送达次数、验证码失败次数或成功下单次数。RPC 失败、超时都不退还名额；限流不能替代后端幂等、库存约束和 Sentinel 容量保护。Lua 保证单次操作原子性，不等于 Redis 故障切换时的额度永不丢失。

登录现在进入同一个限流阶段：每手机号任意 60 秒最多获准 5 次；第六次返回 429，不调用 Auth，也不设置 Cookie。RPC 失败仍不返还名额。

## RPC 引用与调用

沿用后端当前的 **dubbo 协议 + Hessian2**，不改 Java 接口，不切换 Triple，不让网关依赖 Java API 包。

```text
HTTP GET → Route → 平铺查询参数 Map
HTTP POST/PUT/PATCH/DELETE → Route → JSON 嵌套 Map
参数列表 []any{Map} → 复用 GenericService → Invoke → Java 服务
HTTP JSON ← 规整返回 Map/列表 ← Hessian2 解码结果 ← Dubbo-go
```

- `rpc/sdk.go` 创建一个共享 Dubbo 客户端，按 Java 的 `register-mode: instance` 使用应用级发现。注册中心地址、Namespace、账号复用 Bootstrap；`dubbo.registry-group` 对齐 Java 的 `NACOS_DUBBO_GROUP`，与每条 Route 的接口 group 无关。
- Manifest 的 `serviceName` 传入 `provided-by`，说明接口由哪个应用提供；接口全名、group、version 决定调用目标，方法名/参数类型在每次 `Invoke` 时传入。
- `rpc/client.go` 以 `(serviceName, interfaceName, dubboGroup, dubboVersion)` 缓存泛化引用。同接口不同方法复用同一引用，首次并发访问只创建一次，创建失败可在下次请求重试。
- 引用背后的实例列表、连接复用和随机负载均衡由 SDK 管理。关闭自动调用重试（failfast / retries=0），不把引用创建重试误当作业务请求重试。
- 路由变化后按新契约调用；不再使用的旧引用暂时保留到进程退出，不自行销毁可能仍有在途调用的 SDK 对象。本阶段未做长期版本迭代的引用回收。

`httpapi/behavior.go` 选择参数解析函数；普通解析在 `httpapi/request.go`，支付宝专用解析在 `httpapi/alipay.go`，最终都返回 Dubbo 参数列表：

- `queryArguments` 处理 GET：`?spuId=123` 变成 `map[string]any{"spuId":"123"}`。值保留字符串，由 Java 根据 DTO 字段类型转换。拒绝重复键、嵌套写法、`class` 类型提示及 GET 请求体；零参数接口不接收额外查询参数。
- `bodyArguments` 处理普通 POST/PUT/PATCH/DELETE：要求 `Content-Type: application/json`（可带 charset），根节点必须是一个 JSON 对象。嵌套对象、数组、字符串、布尔值和 null 保留结构；单 DTO 空对象用 `{}`，不能省略 Body。零参数接口允许空 Body 或 `{}`。非 GET 不混入 URL 查询参数，普通接口仍不支持表单或文件上传。
- `alipayNotifyArguments` 仅用于 `IPaymentService.handleAlipayNotify`：POST 表单 `application/x-www-form-urlencoded` 转为 `[]any{map[string]any{"params": params}}`，对应 `AlipayNotifyCommandDTO.params`。只解码一次，完整保留字符串值、空值和未知字段；拒绝重复键、空键、保留的 `class` 类型提示、格式错误、URL 混参及超过 1 MiB 的请求体。验签和支付状态处理仍由 Payment 负责，不改 Java；成功/失败由专用纯文本响应处理。
- 使用标准库 `Decoder.UseNumber`，避免先把数字解成 float64。`normalizeArgument` 将整数转成 int64；小数、科学计数法和超出 int64 的数字转为原始数字文本，由 Java 按具体 DTO 字段类型转换（整数字段使用整数字面量，金额也可直接传十进制字符串）。因此 Long ID 和 BigDecimal 不经过网关的浮点中转；若后端字段是无具体类型的 `Object`/`Map<String,Object>`，小数会保持字符串，而不是自动推断业务类型。
- 拒绝任意层次的 `class` 类型提示、超过 64 层的嵌套、多个连续 JSON 值/尾随垃圾内容；请求体最多 1 MiB。字段名称及层次需要与后端 DTO 对齐，网关不持有 DTO 字段元数据，不替后端做必填/业务校验。

响应直接输出业务对象的 JSON，不增加 RPC `Result` 包装。Hessian Map 可能为 `map[any]any`，先递归转换字符串键 Map、去除泛化对象的 `class` 类型提示，再编码 JSON。保留整数值，但前端仍需避免用 JavaScript Number 无损表达超大 Long；统一 ID 展示策略尚未在这里改动。

参数格式错误返回 400，非 JSON 请求体返回 415，请求体超过 1 MiB 返回 413；识别到请求期限耗尽返回 504；其他无法识别的 RPC 失败返回安全的 502，不公开内部堆栈。

### 公共异常的网关侧适配

- `apperror/error.go` 只定义公共错误契约：`AppException` 的 `Code/Info/Category`；`ErrorCategory.Name` 承接 Java 枚举名称。
- `rpc/errors.go` 在首次响应解码前注册两个 Java 全类名的 Hessian 映射。只对齐公共异常，不引入服务 API 包，不逐个注册业务 DTO。承接类型只实现 Go `error`，不嵌入 SDK 的 `Throwable`，避免被再次收拢为通用异常而丢字段。
- `server/errors.go` 用 `errors.As` 读取具体错误类型并分类，由统一响应出口处理。普通接口的有效公共异常输出 `{code,info}`；不解析 `err.Error()` 字符串，不从业务 code 猜 HTTP 状态码，正常返回对象保持原样。
- category 映射：`INVALID_ARGUMENT→400`、`UNAUTHENTICATED→401`、`FORBIDDEN→403`、`NOT_FOUND→404`、`CONFLICT→409`、`INTERNAL→500`、`UNAVAILABLE→503`。
- 公共异常缺字段、分类未知或分类为 `SUCCESS`：返回 `502 / INVALID_RPC_ERROR`；未识别的异常、网络/发现故障：返回 `502 / RPC_FAILED`。可识别的请求超时继续返回 `504 / RPC_TIMEOUT`。不会将异常伪装成 200。

**项目配置：** 各 Java 服务的 `Application.main` 已在 Spring/Dubbo 初始化前设置 `dubbo.compact.enable=false`，避免旧版泛化兼容路径将公共异常包装成丢失业务字段的 `GenericException`。这是已有的项目约定，不需要新增错误 attachment 或改成 `Result<T>`；Go 端通过 Hessian 类型映射接收原始公共异常，普通泛化 DTO 仍使用 Map。

完整 HTTP 分类映射由 `server/errors_test.go` 覆盖；真实 Java 服务到 Go 网关的异常传递仍需部署联调。先前的离线 Java 样本目录已移除，普通 RPC wire 测试保留。

### 特殊接口的后处理

`httpapi/behavior.go` 为接口装配成功/失败响应函数，Auth 的实现位于 `httpapi/auth.go`，支付宝的实现位于 `httpapi/alipay.go`。普通接口使用 `httpapi/response.go` 的 `jsonResponse`，不新增 Result 包装；全部准备成功之后才由 `writeResponse` 真正提交状态、头和 Body。

- login/refresh：校验 Auth 返回的 `user + credential`，JSON 只输出 `{user: ...}`（AuthUserDTO 的五个公开字段）；将 `sessionId`、`refreshTokenId` 分别写为 `sessionId`、`refreshToken` Cookie，Max-Age 使用 Auth 返回的两个 TTL。先完成全部校验和 JSON 编码再写 Header，结果缺字段/凭证非法时返回安全 502，不设置半套 Cookie。
- logout：Auth 的 void RPC 成功后清除两个 Cookie，返回 `200 + null`；RPC 失败不清除 Cookie，保留重试撤销的机会。登录/刷新失败也不改写已有 Cookie。
- Cookie 均为 host-only、`Path=/`、`HttpOnly`、`SameSite=Lax`，签发与删除使用相同属性。根路径使路由别名、refresh 和 logout 均可取得凭证；前处理仍仅在 Auth refresh/logout 向 RPC 透传 refreshToken。Auth 三类响应均设置 `Cache-Control: no-store`。
- `server.cookie-secure` 默认 false 供本地 HTTP 使用；公网 HTTPS **必须设置 `GATEWAY_COOKIE_SECURE=true`**，即使 HTTPS 在 Nginx 终止。网关不信任请求自报的 `X-Forwarded-Proto` 来决定 Secure。配置只在启动时装配，修改后重启。
- 支付通知：仅当 Payment 的 RPC 正常返回字符串 `success` 时，输出 `200 + text/plain + success`，不带引号或换行。参数错误、RPC 异常、超时、未知返回值均输出相应非 2xx 状态和纯文本 `failure`，不把内部错误交给支付宝，不伪造成功确认。

上线前需将 `ALIPAY_NOTIFY_URL` 设置成真实公网网关地址加 `/api/payments/alipay/notify`，现有 Payment 配置的 localhost 默认值不能用于支付宝回调。Auth 的短信校验已按[阿里云 API 契约](https://help.aliyun.com/en/pnvs/developer-reference/api-dypnsapi-2017-05-25-checksmsverifycode)同时检查 SDK `Success=true` 和 `Model.VerifyResult=PASS`；空响应、缺失核验结果和未知结果均不通过，不能只凭 API 调用成功放行。

默认 RPC 超时 3 秒，由 `GATEWAY_RPC_TIMEOUT` 调整。调用时将剩余期限传给 SDK；Dubbo 协议同步调用不保证 Go context 取消后立即中断网络等待，首次引用初始化也受 SDK 自身网络期限约束，不能把这个配置理解成涵盖启动/发现的绝对总期限。后端已经执行的请求不会因为网关超时而被撤销。

## 运行与构建

使用 Go 1.26.5 或更新版本，在本目录执行：

```powershell
go run ./cmd/gateway -config configs/bootstrap.yaml -observability ../deploy/observability/otel/gateway.yaml
go build -o gateway.exe ./cmd/gateway
go test ./...
```

启动前需运行 Nacos、Redis，并导入 `deploy/nacos/configs`，包括网关主配置、空 catalog 与空 traffic。业务服务启动后发布版本契约并自动登记；在 traffic 的 `services` 中填写已登记版本的 `defaultVersion` 后，相应 HTTP 接口才会启用。初始化器只补缺失配置，不覆盖已有值；**已经导入过网关 YAML 时，需要把新增的 `server.cookie-secure`（以及缺失的 `dubbo` 配置）同步到已有 DataId，再重启网关**。

Nacos SDK 固定为 `v2.3.5`，使用 Nacos 2.x+ 的配置客户端。除 HTTP 端口 8848 外，SDK 默认还需要访问服务端 gRPC 端口 9848；Docker 端口映射/容器网络要同时可达。`NACOS_SERVER_ADDR` 使用 `host:port`，不带 `http://`；Compose 中可设置为 `nacos:8848`。

Dubbo-go 固定为 `v3.3.2`，Hessian2 库为 `v1.12.5`。Dubbo 服务发现的 Nacos 连接由 Dubbo-go 管理，不与我们拉取路由配置的 Client 混为一个对象。Java 服务注册地址必须是网关实际可达的地址；仅能访问 Nacos 不代表能访问后端 Dubbo 端口。

默认 HTTP 地址为 `0.0.0.0:8080`，通过远端主配置的 `server.listen-address` 或其占位符 `GATEWAY_LISTEN_ADDRESS` 调整。`main` 加载配置和路由后创建 TCP 监听器，`http.Server` 负责 accept、连接 goroutine 和 HTTP 协议处理。

后端发布清单、traffic 已设置默认版本且实例可达后可以验证：

```powershell
curl.exe -i "http://127.0.0.1:8080/api/goods/detail?spuId=123"
# OPTIONAL_LOGIN GET：无 Cookie 时匿名查询；spuId 需换成实际存在的商品。
curl.exe -i -X POST http://127.0.0.1:8080/api/auth/login
# 400：此示例缺少 JSON 参数；真实登录应提供 phone/code，成功后通过 Set-Cookie 签发凭证。
curl.exe -i http://127.0.0.1:8080/api/not-implemented
# 404：未注册的接口。
```

按 `Ctrl+C` 关闭：先停止接受新连接，再等待当前请求结束，最多等待 5 秒；超时后关闭剩余连接。随后关闭 Dubbo 客户端设施、路由监听及配置客户端。请求头读取期限为 5 秒，整个请求（含 Body）读取期限为 15 秒，空闲连接期限为 60 秒。

SDK 日志与缓存默认写入 `runtime/nacos`（已忽略），可通过 `NACOS_LOG_DIR`、`NACOS_CACHE_DIR` 改路径。不要记录或提交运行时缓存，其中可能包含配置内容。

## 本地验证

`go test ./...` 不需要启动 Nacos、外部 Redis 或 Java 服务。除原有配置/路由、RPC 引用与 GET/JSON 测试，还覆盖四种身份策略、过期/故障区分、伪造身份拒绝、特殊凭证提取、重复 Cookie、并发请求身份隔离。限流测试使用仅供测试的 miniredis，在本进程内启动临时 Redis 协议服务并执行实际 Lua 脚本，验证多客户端并发额度、同毫秒记录、滑动窗口边界、TTL 清理、拒绝不续期、脚本缓存重载、Redis 故障及 HTTP 429/503；不等于真实 Redis 部署联调。Session 测试还用真实客户端的命令 Hook 检查 GET 坐标和 JSON 解码；Auth 的 Java 单测执行实际 Redisson codec，验证普通 JSON 编码、Long 精度、读写删除和 TTL。`rpc/wire_test.go` 使用真实 Dubbo-go SDK 连接本机测试对端，检查 Dubbo + Hessian2 报文里的 `$invoke`、参数、可信身份 attachments 及返回值，还交替调用同一接口的两个版本，验证报文版本和 DTO 类型隔离，不只是检查内存 Map。

多版本测试额外覆盖完整契约隔离、默认切换和回切、动态目录与订阅、错误配置保留旧表、并发更新一致性，以及 HTTP 请求在途时更新版本仍沿用原契约。

支持 CGO 的环境可额外运行 `go test -race ./...`。真实 Nacos 应用级发现、Java DTO 转换与序列化安全配置、异步商品详情返回值、网络重连仍需部署联调；本地报文测试不等于这些已验证。

已知并发检查问题：Go 1.26.5 下，`TestGenericInvocationOnDubboHessianWire` 关闭连接时可触发 `dubbo-getty v1.4.10` 内部的数据竞争（`session.ReadTimeout/stop` 与 `handleTCPPackage`）。已在本次多版本改造前的代码中复现同一调用栈；因此全量 `-race` 尚未通过，不能把普通测试通过理解为 SDK 已无并发问题。当前路由、配置和 HTTP 模块的并发检查通过；可用 `go test -race -skip '^TestGenericInvocationOnDubboHessianWire$' ./...` 检查其余测试。该 SDK 报文测试继续参加普通全量测试，第三方竞争问题另行处理。

架构回归额外覆盖：仅新增一个处理方案即可接入新接口；通用鉴权仍先执行；参数、凭证、限流、RPC、响应编码各阶段失败均使用该接口的错误格式并保留 Retry-After；错误响应不泄露尚未提交的 Cookie。RPC 边界测试检查 Caller 到 attachment 的转换、匿名请求去除旧身份、保留追踪信息和不修改父 Context。
