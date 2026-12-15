# Group Buy Market Gateway

> 网关按 schema 3 服务清单加载每个版本声明的后端和插件，支持多版本共存、动态订阅、默认版本切换与回切。已支持指定用户和稳定比例灰度，规则在同一份 traffic 中维护。新环境需在流量配置中明确启用服务，见 [版本契约与切换说明](../deploy/nacos/GATEWAY-API.md)。

拼团电商系统的 Go 网关项目。当前支持 Dubbo 转换、普通 HTTP 代理、流式 HTTP/SSE 和 WebSocket。实现 `net/http` 接入、Nacos 配置/路由订阅、Dubbo-go 泛化调用和接口引用复用，以及 **Session 身份识别、权限前处理和三个操作的业务限流规则**。HTTP 层支持 GET 查询参数、非 GET JSON 请求体和支付宝通知表单，已接入公共异常映射、登录/刷新 Cookie 签发、退出 Cookie 清理和支付通知纯文本响应。已接入 OTel、Prometheus 和带链路关联的 JSON/ES 日志；真实部署联调仍待完成，不能把本地测试视为公网安全验收。

## 目录结构

```text
group-buy-market-gateway/
├── go.mod / go.sum        # 依赖与校验信息
├── configs/bootstrap.yaml # 本地 Nacos 坐标和导入清单
├── cmd/gateway/           # 组装组件、共享 Redis 连接池、启动、退出
├── internal/config/      # YAML 合并、环境变量解析、配置结构体
├── internal/nacos/       # Nacos SDK 的薄封装：读取、监听、取消、关闭
├── internal/route/       # Catalog/Manifest/Traffic、版本路由表、订阅同步
├── internal/auth/        # Session JSON 与四种身份访问要求
├── internal/ratelimit/   # 规则模型、准入判断、Redis Lua（不绑定具体 RPC 接口）
├── internal/rpc/         # Dubbo SDK、泛化调用、引用缓存、身份 attachment 适配
├── internal/telemetry/   # OTel SDK、HTTP 埋点、OTLP 导出、独立 Metrics 监听器
├── internal/logging/     # slog JSON、Context 关联、有界 ES 异步批量投递
├── internal/httpapi/     # 固定主流程、接口处理方案装配、HTTP 参数与响应适配
├── .gitignore
└── README.md
```

## 本轮审查入口

先阅读 [通用化改造与审查说明](REVIEW.md)：按契约、编译、请求流程、组件、HTTP 通道和升级步骤分块说明。

1. `route/model.go / backend.go / behavior.go`：公共入口、协议后端、处理声明。
2. `route/router.go`：编译完整快照并原子切换，保持灰度和在途请求一致性。
3. `httpapi/gateway_routing_handler.go / registry.go / behavior.go`：通用入口、注册表、阶段编排。
4. `httpapi/dubbo_pipeline.go / http_pipeline.go / http_proxy.go`：Dubbo 完整响应转换与 HTTP/流式/升级传输。
5. `httpapi/plugin_adapter_*.go`：单 DTO、JSON、认证 Cookie 和支付宝回调的适配器。
6. `cmd/gateway/main.go / http.go`：装配、监听与退出。

新增接口组合已有组件时，只需发布新版本契约并调整流量，不需要修改网关绑定表。新增组件实现需注册并重新发布网关。主流程固定阶段顺序，配置不能跳过通用鉴权。`requestFailure / response` 保留为完整响应通道的内部模型；HTTP 代理直接传输上游响应。

## 配置从哪里来

本地 `configs/bootstrap.yaml` 只保存引导信息。默认使用：

- Nacos 地址 `127.0.0.1:8848`，Namespace ID `group-buy-market-dev`，Group `GROUP_BUY_MARKET`。
- `imports` 当前只加载 `group-buy-market-gateway.yaml`，HTTP、Redis、Dubbo 配置都在这一份文件中；后续需要扩展配置时仍可按顺序追加，后面的同名字段覆盖前面的，映射递归合并，列表整体替换。
- `gateway-catalog-data-id` 指向 `group-buy-market-gateway-catalog.json`，各服务版本的清单 DataId 从目录发现。
- `gateway-traffic-data-id` 指向 `group-buy-market-gateway-traffic.json`，指定服务默认版本和灰度规则，单个入口可用 `routeOverrides` 指定目标服务及版本，独立热更新。

支持 `${ENV}`、`${ENV:default}`、嵌套默认值。它们表示环境变量，不实现 Spring 属性引用或表达式引擎。网关主配置使用 `server`、`redis`、`dubbo` 节点，不导入或适配 Java 公共 Redis 文件；Redis 的环境变量名称、默认值保持一致。网关与 Auth 必须连接同一个 Redis database；启动时创建共享连接池并 PING，失败则停止启动。Java 服务的公共 Redis 配置不变，网关也不导入 MyBatis 等用不到的 Java 配置。

普通配置只在启动时读取，修改后重启网关。接口目录、流量引用的契约和默认/灰度规则动态监听，与普通配置生命周期分开。新建的远端主配置位于 `deploy/nacos/configs/services/group-buy-market-gateway.yaml`，现有初始化器会按文件名导入，不需要修改脚本。

## 路由是怎么形成的

`route/synchronizer.go` 中的 `Synchronizer` 从配置中心读取并同步路由；`route/router.go` 中的 `Router` 持有生效快照并提供查询入口。一次请求先调用 `Router.Match` 得到固定了服务快照的 `VersionSelector`，再调用 `SelectForDispatch(selector, userID)` 得到包含服务名、版本、权限和执行计划的 `Dispatch`。

入口装配时，各接口与实际组件的对应关系如下：

| 使用方需要的接口 | 实际实现 | 职责 |
| --- | --- | --- |
| `httpapi.RouteMatcher` | `route.Router` | 根据 HTTP 方法和路径匹配入口策略 |
| `route.VersionSelector` | `entrySelector`（route 包内部） | 按身份和流量规则选版，取得对应路由 |
| `httpapi.RPCInvoker` | `rpc.Client` | 执行 Dubbo 泛化调用 |
| `route.ConfigSource` | `nacos.ConfigClient` | 读取配置并订阅变更 |
| `config.Source` | `nacos.ConfigClient` | 启动时读取普通配置 |
| `auth.SessionStore` | `auth.RedisSessionStore` | 读取登录 Session |
| `ratelimit.Store` | `ratelimit.RedisStore` | 原子申请限流名额 |

Registry 将路由声明的适配器和插件绑定到执行计划，限流插件共用启动时创建的限流器。每条 Route 的行为声明在快照发布前编译为只读执行方案，请求内数据保存在独立的 `routeRequest` 中。

```text
Catalog + Traffic → 启用版本的 Manifest → 各目标独立的契约和执行计划
Traffic + 各目标契约 → 入口索引（显式入口规则优先，其余继承服务规则）
请求：HTTP 方法 + 路径 → 固定入口规则 → 按需识别用户 → 选服务和版本 → 该版完整 Route
```

`route/model.go` 对齐 Java 的 schema 3 契约，`serviceVersion` 同时标识服务发布版本与路由清单。Dubbo 引用使用单条路由的 `backend.dubbo.dubboVersion`，HTTP Nacos 实例按 `metadata.serviceVersion` 过滤。`route/traffic.go` 表达默认版本、可选灰度规则，以及指定用户优先、SHA-256 稳定分桶的选版算法。Nacos Group 用于定位配置和注册记录，路由内的 Dubbo group 用于匹配 RPC 接口。

`Synchronizer` 对 catalog、traffic 和版本契约先监听再读取；回调只发变化通知，单个更新流程重新读取当前配置。请求只查本机 Map，不访问 Nacos。

- 同一服务的不同版本允许路径重复，分别保存完整契约；不同服务也可以登记同一入口。多个启用服务声明同一入口时，由 `routeOverrides` 明确流量去向，有歧义时拒绝更新。
- catalog 登记仅使版本可被发现，不自动启用流量。仅在 `services` 中启用的版本及被入口规则直接引用的路径接流量。
- 选中版本缺接口返回 404，不借用另一版的权限、参数或调用信息。同版本内容变化拒绝，改接口需发布新版本。
- 全部契约、入口策略和目标引用校验成功后，一次性切换只读快照。`Router.Match` 固定本次入口规则和候选目标，查询身份后再调用 `SelectForDispatch(selector, userID)` 选版；身份查询期间的热更新不影响本次请求。后续鉴权、参数绑定和 RPC 沿用选中的 Route。
- 默认或灰度版本指向未加载契约、读取失败、配置非法或冲突时，整次更新不生效，保留旧快照并每 5 秒重试。首次加载无旧表可保留则停止启动。
- `dataIds: []` 与 `services: {}` 是合法的初始空配置，允许业务服务稍后登记；已经登记也仍需配置流量。删除配置或空文本不是清空命令。
- 默认版本切换可热更新，回切同理；删除版本前先撤销服务规则和入口规则对它的引用。新表生效后才取消移除版本的订阅。
- SDK 的普通磁盘快照回退仍关闭；退出取消监听并关闭客户端。请求日志与 Trace 带选中的服务名、服务版本。

默认/灰度配置示例、分桶协议、启用和回切步骤见 [网关契约说明](../deploy/nacos/GATEWAY-API.md#默认版本灰度配置与请求流程)。读取器兼容原有 schema 1 服务规则。跨服务切换示例及 schema 2 升级顺序见同一文档。

Dubbo 实例发现与负载均衡交给 Dubbo-go；HTTP 按路由选中的服务名和版本，从 Nacos 订阅的健康 HTTP 实例中选择节点。节点上下线时由注册中心更新实例列表。HTTP 查不到路由返回 **404**，已注册接口先执行访问要求校验再调用 RPC。Auth 的 login/refresh/logout 和 Payment 的 handleAlipayNotify 已解除原先的 **501** 保护，按正常流水线执行；refresh 缺少凭证仍先返回 **401**。schema 3 专用处理由 behavior 声明，独立于接口名和方法名。

## 身份与权限前处理

主线：`匹配服务并固定快照 → 灰度需要时识别 Session → 选版/查 Route → 按选中版本鉴权 → afterAuthorize（默认空） → 参数转换 → beforeInvoke（凭证提取、业务限流等） → RPC → 准备响应 → 统一写回`。`httpapi/request_auth.go` 负责请求身份识别、结果复用与访问权限检查；`httpapi/plugin_cookie_credentials.go` 按路由配置提取 Cookie 凭证；`auth/session.go` 负责身份准入判断；`auth/redis.go` 负责读取 Session。身份与限流是独立阶段，不重写后端业务。

| access | 身份处理 |
| --- | --- |
| PUBLIC | 鉴权不要求身份，业务 RPC 不携带已识别身份；有生效的灰度规则时可为选版查询 Session |
| OPTIONAL_LOGIN | 无凭证或已过期按匿名；有效 Session 则透传身份 |
| LOGIN | 必须有有效 Session，否则 401；USER、ADMIN 均可 |
| ADMIN | 必须登录，且 role=ADMIN；未登录 401，角色不符 403 |

认证从 Cookie `sessionId` 读取 Redis 的 `session:<sessionId>`，取得 `sessionId/userId/role`，再按 `userId` 检查 `auth:banned-user:<userId>`。User 的管理员封禁用例先提交数据库，再调用 Auth 写入标记。同一账号的既有 Session 在下次鉴权时被拦截。LOGIN/ADMIN 返回 403，OPTIONAL_LOGIN 和灰度选版将封禁账号视作匿名。单机 Redis 通过 Lua 一次完成两项检查，脚本缓存未命中时会补发 EVAL。超时为 1 秒，结果在本次请求内复用。脚本按十进制原文提取长整型 ID，Go 解码后再次核对。这里依赖两个键在同一 Redis 实例，不支持跨分片执行。

普通 Dubbo 和 HTTP 后端只接收经认证的 `x-gbm-user-id`、`x-gbm-role`。原始凭证仅由明确声明的 Dubbo 凭证插件按需透传。HTTP 代理双向过滤平台的 `sessionId` 和 `refreshToken`，保留业务 Cookie。

`requestAuth` 为每个请求复用一次 Session 查询的结果，选入灰度也必须满足该版本的 LOGIN/ADMIN 权限。有生效灰度时，缺失或过期 Session 使用默认版本；100% 只覆盖有效登录用户，全量发布需要修改 defaultVersion。灰度响应禁止缓存并标记 Vary: Cookie。

Session 已过期与基础设施故障分开：Redis 查询失败、JSON 损坏、身份字段缺失/不匹配均返回 **503**，包括 OPTIONAL_LOGIN，不悄悄变成匿名访问。同名凭证 Cookie 或超长凭证返回 **400**。不记录 Cookie、Session JSON 或刷新令牌。

路由在 `beforeInvoke` 中用 `attach-cookie-credentials.v1` 声明必需和可选的 Cookie 凭证。

- login：没有额外身份前处理，手机号/验证码仍由 JSON 参数转换交给 Auth。
- refresh：只提取 `refreshToken` Cookie 放入 `x-gbm-refresh-token`，不要求 Session 有效；凭证有效性由 Auth 校验。
- logout：提取携带的 `sessionId`、`refreshToken`，作为待撤销凭证交给 Auth，不把凭证存在当作认证成功。
- 普通业务请求即使带了 refreshToken，也不向下游传递它。

Auth 的 `RedisLoginSessionRepository` 将短期访问凭证写为 `AccessSession` JSON。网关只读取访问凭证和封禁标记，不读取长期登录记录。

变更 Session 存储格式时须同时核对 Auth 写入模型与网关解码测试。

这不是完整公网安全方案：资源归属仍由业务服务校验，后端 RPC/Redis 应限制内网访问；Cookie 安全属性已设置，但跨站请求防护、CORS 和前后端部署方式仍需结合真实环境验收。

## 业务限流

只做三个业务操作的请求准入，不增加 IP 规则、黑名单、封号或按结果统计的风控。初始规则与接口绑定集中在 `internal/httpapi/behavior.go`，`internal/ratelimit/rules.go` 只定义规则模型：

| 操作 | 主体 | 显式算法 | 规则 |
| --- | --- | --- | --- |
| IAuthService.sendVerifyCode | DTO 的 phone | Cooldown | 两次获准请求间隔至少 60 秒 |
| IAuthService.login | DTO 的 phone | SlidingWindow | 任意 60 秒最多获准 5 次 |
| IOrderService.createOrder | Session 确认的 userId | SlidingWindow | 任意 10 秒最多获准 3 次 |

按路由声明中的规则 name 和 subject 共用额度，不按 HTTP 路径创建独立额度；同一操作换 URL 别名、不同网关实例、同一用户换 Session，都不能多领一份额度。不同操作、手机号或 userId 相互独立。未匹配规则的接口不查询限流 Redis。

- `limiter.go` 复用解析好的参数 Map，手机号严格对齐 Auth 的 11 位大陆手机号字符串格式；不重复读取 Body，不把手机号存在当作已认证身份。下单只能用前处理建立的可信 userId，不信任请求体/Header 自报身份，不再次查询 Session。
- `cooldown.lua` 用 `SET NX PX` 原子设置冷却标记，同时返回拒绝时的剩余 TTL；拒绝不会延长冷却时间。
- `sliding_window.lua` 使用 ZSET 保存获准请求，原子完成清理过期记录、计数、判断和加入本次记录。使用 Redis 时间和随机唯一 member；同一毫秒的并发请求不互相覆盖。每次放行设置 TTL，拒绝不新增记录、不刷新 TTL。
- `redis.go` 根据规则的 `algorithm` 选择脚本，不再根据 `limit == 1` 猜算法。Cooldown 要求 limit 为 1；SlidingWindow 支持任意正次数，包括 1。未知算法/非法组合拒绝执行，不会默默回退。用 `go:embed` 把脚本编入二进制；无需手工初始化 Redis key，也无需部署独立 Lua 文件。SDK 使用 EVALSHA，脚本缓存丢失时回退 EVAL。Redis 账号需允许对应脚本及脚本内命令。
- `httpapi/plugin_rate_limit.go` 把额度不足转换为 **429 / BUSINESS_RATE_LIMITED**，附带向上取整秒数的 `Retry-After`。限流 Redis 故障返回 **503 / RATE_LIMIT_UNAVAILABLE**，不冒充 429，也不默默放行。手机号格式错误返回 400，缺少下单可信身份返回 401。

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
- `manifestMapping` 通过 Dubbo-go 的服务名映射扩展将引用绑定到清单唯一指定的应用，实例订阅、元数据读取仍由 SDK 完成。3.3.2 使用 `provided-by` 时旧应用集合会与首次通知相同，可能跳过首次订阅。此扩展在网关消费进程全局注册。
- `rpc/client.go` 以 `(serviceName, interfaceName, dubboGroup, dubboVersion)` 缓存泛化引用。同接口不同方法复用同一引用，首次并发访问只创建一次，创建失败可在下次请求重试。
- 引用背后的实例列表、连接复用和随机负载均衡由 SDK 管理。关闭自动调用重试（failfast / retries=0），不把引用创建重试误当作业务请求重试。
- 每次切换及每分钟检查停流目标。连续停流 5 分钟并且没有调用方的 Dubbo 引用才会回收。HTTP 按服务名共享订阅，所有 HTTP 版本都停流 5 分钟后取消。每次转发在版本匹配、启用、健康且权重大于零的实例中等概率选择。

`httpapi/registry.go` 编译声明并选择参数解析函数；普通解析在 `httpapi/plugin_adapter_single_dto.go`，支付宝专用解析在 `httpapi/plugin_adapter_alipay.go`，最终都返回 Dubbo 参数列表：

- `queryArguments` 处理 GET：`?spuId=123` 变成 `map[string]any{"spuId":"123"}`。值保留字符串，由 Java 根据 DTO 字段类型转换。拒绝重复键、嵌套写法、`class` 类型提示及 GET 请求体；零参数接口不接收额外查询参数。
- `bodyArguments` 处理普通 POST/PUT/PATCH/DELETE：要求 `Content-Type: application/json`（可带 charset），根节点必须是一个 JSON 对象。嵌套对象、数组、字符串、布尔值和 null 保留结构；单 DTO 空对象用 `{}`，不能省略 Body。零参数接口允许空 Body 或 `{}`。非 GET 不混入 URL 查询参数，普通接口仍不支持表单或文件上传。
- `alipayFormRequestAdapter` 仅用于 `IPaymentService.handleAlipayNotify`：POST 表单 `application/x-www-form-urlencoded` 转为 `[]any{map[string]any{"params": params}}`，对应 `AlipayNotifyCommandDTO.params`。只解码一次，完整保留字符串值、空值和未知字段；拒绝重复键、空键、保留的 `class` 类型提示、格式错误、URL 混参及超过 1 MiB 的请求体。验签和支付状态处理仍由 Payment 负责，不改 Java；成功/失败由专用纯文本响应处理。
- 使用标准库 `Decoder.UseNumber`，避免先把数字解成 float64。`normalizeArgument` 将整数转成 int64；小数、科学计数法和超出 int64 的数字转为原始数字文本，由 Java 按具体 DTO 字段类型转换（整数字段使用整数字面量，金额也可直接传十进制字符串）。因此 Long ID 和 BigDecimal 不经过网关的浮点中转；若后端字段是无具体类型的 `Object`/`Map<String,Object>`，小数会保持字符串，而不是自动推断业务类型。
- 拒绝任意层次的 `class` 类型提示、超过 64 层的嵌套、多个连续 JSON 值/尾随垃圾内容；请求体最多 1 MiB。字段名称及层次需要与后端 DTO 对齐，网关不持有 DTO 字段元数据，不替后端做必填/业务校验。

响应直接输出业务对象的 JSON，不增加 RPC `Result` 包装。Hessian Map 可能为 `map[any]any`，先递归转换字符串键 Map、去除泛化对象的 `class` 类型提示，再编码 JSON。保留整数值，但前端仍需避免用 JavaScript Number 无损表达超大 Long；统一 ID 展示策略尚未在这里改动。

参数格式错误返回 400，非 JSON 请求体返回 415，请求体超过 1 MiB 返回 413；识别到请求期限耗尽返回 504；其他无法识别的 RPC 失败返回安全的 502，不公开内部堆栈。

### 公共异常的网关侧适配

- `apperror/error.go` 只定义公共错误契约：`AppException` 的 `Code/Info/Category`；`ErrorCategory.Name` 承接 Java 枚举名称。
- `rpc/errors.go` 在首次响应解码前注册两个 Java 全类名的 Hessian 映射。只对齐公共异常，不引入服务 API 包，不逐个注册业务 DTO。承接类型只实现 Go `error`，不嵌入 SDK 的 `Throwable`，避免被再次收拢为通用异常而丢字段。
- `httpapi/errors.go` 用 `errors.As` 读取具体错误类型并分类，由统一响应出口处理。普通接口的有效公共异常输出 `{code,info}`；不解析 `err.Error()` 字符串，不从业务 code 猜 HTTP 状态码，正常返回对象保持原样。
- category 映射：`INVALID_ARGUMENT→400`、`UNAUTHENTICATED→401`、`FORBIDDEN→403`、`NOT_FOUND→404`、`CONFLICT→409`、`INTERNAL→500`、`UNAVAILABLE→503`。
- 公共异常缺字段、分类未知或分类为 `SUCCESS`：返回 `502 / INVALID_RPC_ERROR`；未识别的异常、网络/发现故障：返回 `502 / RPC_FAILED`。可识别的请求超时继续返回 `504 / RPC_TIMEOUT`。不会将异常伪装成 200。

**项目配置：** 各 Java 服务的 `Application.main` 已在 Spring/Dubbo 初始化前设置 `dubbo.compact.enable=false`，避免旧版泛化兼容路径将公共异常包装成丢失业务字段的 `GenericException`。这是已有的项目约定，不需要新增错误 attachment 或改成 `Result<T>`；Go 端通过 Hessian 类型映射接收原始公共异常，普通泛化 DTO 仍使用 Map。

完整 HTTP 分类映射由 `httpapi/errors_test.go` 覆盖；真实 Java 服务到 Go 网关的异常传递仍需部署联调。先前的离线 Java 样本目录已移除，普通 RPC wire 测试保留。

### 特殊接口的后处理

`httpapi/registry.go` 按路由声明装配成功/失败响应函数，Auth 的实现位于 `httpapi/plugin_adapter_auth_cookies.go`，支付宝的实现位于 `httpapi/plugin_adapter_alipay.go`。普通接口使用 `httpapi/plugin_adapter_json.go` 的 `jsonResponseAdapter`，不新增 Result 包装；全部准备成功之后才由 `writeResponse` 真正提交状态、头和 Body。

- login/refresh：校验 Auth 返回的 `user + credential`，JSON 只输出 `{user: ...}`（AuthUserDTO 的五个公开字段）；将 `sessionId`、`refreshTokenId` 分别写为 `sessionId`、`refreshToken` Cookie，Max-Age 使用 Auth 返回的两个 TTL。先完成全部校验和 JSON 编码再写 Header，结果缺字段/凭证非法时返回安全 502，不设置半套 Cookie。
- logout：Auth 的 void RPC 成功后清除两个 Cookie，返回 `200 + null`；RPC 失败不清除 Cookie，保留重试撤销的机会。登录/刷新失败也不改写已有 Cookie。
- Cookie 均为 host-only、`HttpOnly`、`SameSite=Lax`。`sessionId` 使用 `Path=/`，`refreshToken` 使用 `Path=/api/auth`，因此依赖刷新凭证的路由需要位于该路径下。签发和退出时会清除旧根路径的 `refreshToken`。Auth 三类响应均设置 `Cache-Control: no-store`。
- `server.cookie-secure` 默认 false 供本地 HTTP 使用；公网 HTTPS **必须设置 `GATEWAY_COOKIE_SECURE=true`**，即使 HTTPS 在 Nginx 终止。网关不信任请求自报的 `X-Forwarded-Proto` 来决定 Secure。配置只在启动时装配，修改后重启。
- 支付通知：仅当 Payment 的 RPC 正常返回字符串 `success` 时，输出 `200 + text/plain + success`，不带引号或换行。参数错误、RPC 异常、超时、未知返回值均输出相应非 2xx 状态和纯文本 `failure`，不把内部错误交给支付宝，不伪造成功确认。

上线前需将 `ALIPAY_NOTIFY_URL` 设置成真实公网网关地址加 `/api/payments/alipay/notify`，现有 Payment 配置的 localhost 默认值不能用于支付宝回调。Auth 的短信校验已按[阿里云 API 契约](https://help.aliyun.com/en/pnvs/developer-reference/api-dypnsapi-2017-05-25-checksmsverifycode)同时检查 SDK `Success=true` 和 `Model.VerifyResult=PASS`；空响应、缺失核验结果和未知结果均不通过，不能只凭 API 调用成功放行。

默认 RPC 超时 3 秒，由 `GATEWAY_RPC_TIMEOUT` 调整。路由 `backend.dubbo.timeoutMs` 为 0 或省略时沿用该值，1 至 300000 毫秒时覆盖它，同时受父请求截止时间限制。创建订单给 10 秒，普通 HTTP 停机排空窗口为 15 秒。调用时将剩余期限传给 SDK；Dubbo 协议同步调用不保证 Go context 取消后立即中断网络等待，首次引用初始化也受 SDK 自身网络期限约束，不能把这个配置理解成涵盖启动/发现的绝对总期限。后端已经执行的请求不会因为网关超时而被撤销。

## 运行与构建

使用 Go 1.26.5 或更新版本，在本目录执行：

```powershell
go run ./cmd/gateway -config configs/bootstrap.yaml -observability ../deploy/observability/otel/gateway.yaml
go build -o gateway.exe ./cmd/gateway
go test ./...
```

启动前需运行 Nacos、Redis，并导入 `deploy/nacos/configs`，包括网关主配置、空 catalog 与空 traffic。业务服务启动后发布版本契约并自动登记；在 traffic 中按服务或按单个入口选择接收流量的目标。初始化器只补缺失配置，不覆盖已有值；**已经导入过网关 YAML 时，需要把新增的 `server.cookie-secure`（以及缺失的 `dubbo` 配置）同步到已有 DataId，再重启网关**。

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

按 `Ctrl+C` 关闭：先取消 HTTP 长连接（包括 WebSocket），再停止接受新连接，再等待当前请求结束，最多等待 15 秒；超时后关闭剩余连接。随后关闭 Dubbo 客户端设施、路由监听及配置客户端。请求头读取期限为 5 秒，整个请求（含 Body）读取期限为 15 秒，空闲连接期限为 60 秒。

SDK 日志与缓存默认写入 `runtime/nacos`（已忽略），可通过 `NACOS_LOG_DIR`、`NACOS_CACHE_DIR` 改路径。不要记录或提交运行时缓存，其中可能包含配置内容。

## 流量发布与验证

从网关目录执行 `go run ./cmd/traffic -file /tmp/traffic.json` 默认只读。准备完整文件、检查内部服务和提交回切的步骤见 [流量发布](../deploy/nacos/GATEWAY-API.md#发布前检查与回切)。

## 本地验证

`go test ./...` 不需要启动 Nacos、外部 Redis 或 Java 服务。除原有配置/路由、RPC 引用与 GET/JSON 测试，还覆盖四种身份策略、过期/故障区分、伪造身份拒绝、特殊凭证提取、重复 Cookie、并发请求身份隔离。限流测试使用仅供测试的 miniredis，在本进程内启动临时 Redis 协议服务并执行实际 Lua 脚本，验证多客户端并发额度、同毫秒记录、滑动窗口边界、TTL 清理、拒绝不续期、脚本缓存重载、Redis 故障及 HTTP 429/503；不等于真实 Redis 部署联调。Session 测试还用真实客户端的命令 Hook 检查 GET 坐标和 JSON 解码；Auth 的 Java 单测执行实际 Redisson codec，验证普通 JSON 编码、Long 精度、读写删除和 TTL。`rpc/wire_test.go` 使用真实 Dubbo-go SDK 连接本机测试对端，检查 Dubbo + Hessian2 报文里的 `$invoke`、参数、可信身份 attachments 及返回值，还交替调用同一接口的两个版本，验证报文版本和 DTO 类型隔离，不只是检查内存 Map。

多版本测试额外覆盖完整契约隔离、默认切换和回切、动态目录与订阅、错误配置保留旧表、并发更新一致性，以及 HTTP 请求在途时更新版本仍沿用原契约。

支持 CGO 的环境可运行 `go test -race ./...`。本地隔离联调覆盖 Nacos 2.5.1、Redis、两个 HTTP 版本与两个 Java Dubbo 探针版本的切换和回切。业务 DTO、商品详情的异步返回和断网恢复仍需在业务环境验证。

已知并发检查问题：Go 1.26.5 下，`TestGenericInvocationOnDubboHessianWire` 关闭连接时可触发 `dubbo-getty v1.4.10` 内部的数据竞争（`session.ReadTimeout/stop` 与 `handleTCPPackage`）。已在本次多版本改造前的代码中复现同一调用栈；因此全量 `-race` 尚未通过，不能把普通测试通过理解为 SDK 已无并发问题。当前路由、配置和 HTTP 模块的并发检查通过；可用 `go test -race -skip '^TestGenericInvocationOnDubboHessianWire$' ./...` 检查其余测试。该 SDK 报文测试继续参加普通全量测试，第三方竞争问题另行处理。

架构回归额外覆盖：仅通过路由组合已注册组件即可接入新接口；通用鉴权仍先执行；参数、凭证、限流、RPC、响应编码各阶段失败均使用该接口的错误格式并保留 Retry-After；错误响应不泄露尚未提交的 Cookie。RPC 边界测试检查已验证 Session 和原始 Cookie 凭证到 attachment 的转换、匿名请求去除旧身份、保留追踪信息和不修改父 Context。

单独运行以下测试可检查真实注册中心发现、停流回收和回切后重新发现。使用隔离的 Nacos 和已注册的测试服务，按环境设置 `NACOS_NAMESPACE`、账号、`IT_REGISTRY_GROUP` 和 `IT_DUBBO_GROUP`。测试不调用业务方法。

```sh
NACOS_SERVER_ADDR=127.0.0.1:8848 NACOS_NAMESPACE=group-buy-market-dev \
IT_SERVICE=group-buy-market-user IT_INTERFACE=com.github.chenzm77.user.api.IUserService IT_VERSION=1.0.0 \
go test -count=1 -tags integration -run '^TestNacosDubboDiscovery$' ./internal/rpc
go test -run '^$' -bench BenchmarkDispatch -benchmem ./internal/route
```

基准只测入口匹配与选择。普通 `Select` 返回防御性深拷贝，线上 `SelectForDispatch` 只返回服务、版本、权限与执行计划。两者差值不能换算成整条请求的吞吐增益。
