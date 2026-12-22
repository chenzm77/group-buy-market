# 网关通用化改造：审查入口

下文介绍商城部署的契约与插件。网关现已支持按项目选择认证提供方、按 Host 和路径模板路由、静态或 Nacos 上游，以及运行时限额与超时覆盖。其他项目的可执行示例和范围见 [项目接入指南](examples/README.md)。

## 1. 先看契约，确定服务到底在声明什么

从 `internal/route/model.go`、`backend.go`、`behavior.go` 开始。对应的 Java 模型在 `group-buy-market-common/common.gateway`。

- Manifest 使用 **schema 3**，Catalog 使用 schema 2，Traffic 使用 schema 2。
- Route 的公共信息是 `path / httpMethod / access`。
- `backend` 是带类型标记的配置，只能选择 `dubbo` 或 `http` 中的一项。
- `behavior` 指定请求适配器、成功响应适配器、失败响应适配器，以及 `afterAuthorize / beforeInvoke / response` 三个阶段的有序组件列表。
- 每版服务仍发布独立完整契约。组件名和配置也属于这份不可变契约，修改后需要新 `serviceVersion`。

`testdata/contracts/schema3-auth.json` 是真实 Auth 注解对应的完整样例，Java 和 Go 测试共同读取它；`schema3-http.json` 展示 HTTP + Nacos 发现。

Dubbo 后端保留接口名、方法名、参数类型、group、version 和可选调用超时；HTTP 后端声明目标路径、执行模式和超时，服务名和版本取自路由所在的 Manifest。不能为了统一外形把两者都塞进一个 RPC 参数模型。

## 2. 再看配置如何变成可执行方案

阅读 `route/router.go` 的 `replace`，然后看 `httpapi/registry.go` 的 `Compile`。

```text
Catalog + Traffic
  → 读取规则引用的 Manifest，校验同版契约并复用未变化的执行方案
  → 根据服务规则和入口规则校验目标，构建入口索引
  → 全部成功后原子替换快照
```

未知组件、拼错参数、阶段不匹配、HTTP 后端使用 Dubbo DTO 适配器等都在这里拒绝。首次加载失败则不监听 HTTP；运行中失败保留旧快照。每个请求选到的执行方案与路由、版本来自同一份快照。

注册表只存可复用实现，不存「login 方法绑定某组函数」这样的业务路由表。Auth、支付宝的适配实现仍在 `plugin_adapter_auth_cookies.go / plugin_adapter_alipay.go`；它们有业务语义，但由契约显式选用。**新增已支持能力的组合不需要网关发版；新增一种组件实现仍需要网关发版。**

## 3. 请求主流程怎么划分

外层的 `telemetry.HTTP` 建立请求追踪。第二层 [gateway_routing_handler.go](internal/httpapi/gateway_routing_handler.go) 负责路由、选版和鉴权，随后调用第三层 [execution_plan.go](internal/httpapi/execution_plan.go)。每条路由的执行计划持有一个 `protocolPipeline`，进入 [Dubbo 调用流程](internal/httpapi/dubbo_pipeline.go) 或 [HTTP 转发流程](internal/httpapi/http_pipeline.go)。

```text
匹配入口规则 → 按需识别灰度身份 → 选择服务、版本与执行方案 → 通用鉴权
  → afterAuthorize 组件（当前为空）
  → 选定协议处理器
      Dubbo：请求适配 → beforeInvoke 组件 → RPC → 成功适配 → response 组件 → 写回
      HTTP：beforeInvoke 组件 → HTTP 代理 → response 组件 → 传输响应
  失败：errorAdapter → response 组件 → 写回
```

| 位置 | 目的 | 可以访问的数据 |
|---|---|---|
| 通用鉴权 | 执行选定路由的 PUBLIC / OPTIONAL_LOGIN / LOGIN / ADMIN 要求 | HTTP 请求、可信 Session |
| `afterAuthorize` | 仅用于必须早于协议处理的动作，当前无内置插件 | 请求、当前路由允许使用的 Session、路由 |
| `requestAdapter` | Dubbo 的 HTTP 参数转换 | 请求、契约中的参数类型 |
| `beforeInvoke` | 参数准备完成后的调用前策略 | Session、路由、原始 Cookie 凭证；Dubbo 还有 dubboArguments |
| `responseAdapter` | Dubbo 返回值转换；HTTP 使用透传 | RPC 返回值 |
| `errorAdapter` | 把网关各阶段失败转换成接口要求的响应 | requestFailure |
| `response` | 对正常与失败响应应用响应头策略 | 响应头 |

调用前动作优先使用 `beforeInvoke`。每个插件只归属一个阶段，阶段内部按声明顺序执行，遇到失败停止后续调用。路由不能通过重排配置跳过通用鉴权。[`routeRequest`](internal/httpapi/route_request.go) 保存单次请求数据；编译后的方案只读。HTTP 上游返回的非 2xx 是已有 HTTP 响应，保留状态和 Body，不再当成 RPC 异常重包装。

`Registry.Compile` 按后端协议从 `pipelineBinders` 选出绑定函数。它校验该协议的配置并设置 `plan.protocolPipeline`，请求到达时由这条路由的执行计划调用。新增协议需要提供对应的配置、校验和请求处理函数。

## 4. 当前有哪些组件

插件按可复用的动作命名，注册名和 Go 函数用相同的核心词。路由之间的差异通过插件参数声明。绑定特定报文格式的适配器保留契约名称，例如支付宝回调。

在 [NewRegistry](internal/httpapi/registry.go) 查看注册关系。适配器实现在 `plugin_adapter_*.go`，按顺序执行的阶段插件也以 `plugin_` 开头。HTTP 的 `http-forward.v1` 由 HTTP 协议流程直接交给 `HTTPProxy` 转发。

| 声明位置 | 名称 | 行为 |
|---|---|---|
| requestAdapter | [`single-dto.v1`](internal/httpapi/plugin_adapter_single_dto.go) | 原有 GET 平铺参数 / 非 GET 单 JSON DTO |
| requestAdapter | [`alipay-form.v1`](internal/httpapi/plugin_adapter_alipay.go) | 支付表单封装进 DTO 的 params |
| responseAdapter | [`json.v1`](internal/httpapi/plugin_adapter_json.go) | RPC 结果转 JSON |
| responseAdapter | [`issue-auth-cookies.v1`](internal/httpapi/plugin_adapter_auth_cookies.go) | 从 Auth 的 `user + credential` 返回值签发两个认证 Cookie，响应体只写用户公开字段 |
| responseAdapter | [`clear-auth-cookies.v1`](internal/httpapi/plugin_adapter_auth_cookies.go) | 收到成功的 void 返回值后，清除同一组认证 Cookie |
| responseAdapter | [`alipay-text.v1`](internal/httpapi/plugin_adapter_alipay.go) | 校验并输出 success |
| request/responseAdapter | [`http-forward.v1`](internal/httpapi/http_pipeline.go) | HTTP 原始请求、响应传输 |
| errorAdapter | [`json-error.v1`](internal/httpapi/plugin_adapter_json.go) / [`alipay-error.v1`](internal/httpapi/plugin_adapter_alipay.go) | JSON 错误 / 支付 failure 文本 |
| beforeInvoke | [`attach-cookie-credentials.v1`](internal/httpapi/plugin_cookie_credentials.go) | 将声明的原始 Cookie 写入 routeRequest 的凭证字段，交给 Dubbo 调用 |
| beforeInvoke | [`rate-limit.v1`](internal/httpapi/plugin_rate_limit.go) | 按已鉴权用户或 Dubbo DTO 的手机号限流 |
| response | [`set-response-headers.v1`](internal/httpapi/plugin_response_headers.go) | 设置响应头；禁止 Content-Length、Upgrade、Set-Cookie 等受保护头 |

限流参数为 `name / subject / algorithm / windowMs / limit`。商城当前使用 `user` 和 `phone`，还可按 IP、路由或字段限流；`algorithm` 为 `cooldown` 或 `sliding-window`；cooldown 必须 limit=1。user 限流要求路由为 LOGIN/ADMIN。现有 Redis key 和额度语义不变。

`attach-cookie-credentials.v1` 只读取路由声明的 `sessionId` 和 `refreshToken`。刷新用 `{"required":["refreshToken"]}`，缺失时返回 401。登出用 `{"optional":["refreshToken","sessionId"]}`，两者都缺失也继续调用。其他 Dubbo 路由可按需组合这两个列表。重复凭证名或未知名称会使路由装配失败。传递原始凭证不会赋予用户身份或角色。

响应头组件参数示例：`{"set":{"Cache-Control":"no-store","X-API-Revision":"2"}}`。灰度要求的禁止缓存不允许被组件或上游响应覆盖。

## 5. HTTP、流式与 WebSocket 的边界

阅读 `http_proxy.go`、`response_writer.go`、`nacos/http_discovery.go`。

| mode | 传输方式 | timeoutMs 含义 |
|---|---|---|
| `request` | 原始 HTTP 转发，不读取整包做 JSON 转换 | 从选择实例开始到整个响应传输结束 |
| `stream` | 持续转发并及时 Flush，适用于 SSE/流式下载 | 等待上游响应头的期限 |
| `websocket` | HTTP/1.1 GET Upgrade 后双向传输 | 等待握手响应的期限；拒绝握手时覆盖拒绝响应传输 |

超时范围为 1–300000 ms，不包括此前的 Session 读取和调用前插件。响应提交前超时可返回 504；已经提交头之后只能中断传输，不能重写成 JSON 错误。

商城的 Session 模式下，HTTP 保留 Body、查询串、状态、响应 Cookie 和内容类型，目标路径由路由固定声明。删除公网自报的 `x-gbm-*` 和转发身份头，再注入已确认的 UserID 和 role；PUBLIC 不注入身份。业务 Cookie 仍转发，平台认证 Cookie 在请求和响应中都被过滤。下游若信任这些身份头，应限制只能由可信网关访问；WebSocket Origin 和应用消息权限由后端校验。

网关根据入口路径和方法找到服务，再按 Traffic 选版本。HTTP 转发使用选中的服务名和版本。同一服务的所有接口共用一次 Nacos 实例订阅。服务扩缩容时，Nacos 推送更新本地实例列表，路由契约继续有效。

HTTP 服务把 HTTP 监听端口注册在网关配置的 `nacos.http-registry-group` 中（环境变量 `NACOS_HTTP_GROUP`，默认 `GROUP_BUY_MARKET_HTTP`），注册名与 Manifest 的 `serviceName` 一致。实例元数据 `serviceVersion` 必填，HTTPS 端口另设 `scheme=https`，省略时使用 HTTP。使用独立的 HTTP 注册分组可以区分同名服务的 HTTP 端口和 Dubbo 端口。

请求通过本地快照等概率随机选择健康、启用、权重大于零且版本精确匹配的节点。目标版本暂无可用实例时响应 503，后续实例上线后即可接收请求。

HTTP 长连接在退出时主动取消，WebSocket 两端断开；普通在途请求按现有 HTTP Server 的 15 秒退出窗口处理。WebSocket 透传不解析帧，完成日志记录握手状态/连接持续时间，`responseBytes` 不代表 WebSocket 帧流量。

入口仍限制 5 秒读取请求头、15 秒读取完整请求、60 秒空闲连接。因此这里支持流式响应与 WebSocket，不承诺无限时长的流式上传。HTTP 入口可指定 Host、路径参数与末尾 `**`，Dubbo 使用固定路径。停流 5 分钟后回收不再使用的服务订阅和空闲引用。

## 6. Java 服务怎么发布

原有十二个服务继续扫描 `@GatewayApi`，普通路由使用默认适配器；Auth、Order、Payment 显式声明它们需要的组件。例如：

```java
@GatewayApi(path = "/api/auth/refresh", method = GatewayHttpMethod.POST, access = GatewayAccess.PUBLIC,
    responseAdapter = "issue-auth-cookies.v1",
    beforeInvoke = @GatewayPlugin(name = "attach-cookie-credentials.v1",
        config = "{\"required\":[\"refreshToken\"]}"),
    responsePlugins = @GatewayPlugin(name = "set-response-headers.v1",
        config = "{\"set\":{\"Cache-Control\":\"no-store\"}}"))
AuthTokenIssueResultDTO refresh();
```

Java HTTP 服务可以提供一个 `GatewayRouteContributor` Bean 返回显式 HTTP 路由，并沿用 `GatewayApiRegistration` 的 ApplicationReadyEvent 发布及 Catalog CAS 登记。它不会自动创建 HTTP Server 或注册 Nacos 实例；由 HTTP 服务自己的框架负责这两件事。只有 HTTP 路由贡献者时可以不导出 Dubbo 接口。重复路径仍由最终 Manifest 拒绝。

```java
@Bean
GatewayRouteContributor httpRoutes() {
    return version -> List.of(new GatewayRoute("/api/demo/stream", GatewayHttpMethod.GET,
        GatewayAccess.PUBLIC,
        new GatewayBackend("http", null, new GatewayBackend.Http("/events", "stream", 5000)),
        new GatewayBehavior("http-forward.v1", "http-forward.v1", "json-error.v1",
            List.of(), List.of(), List.of())));
}
```

配置类还需装配本服务名称、版本的 `GatewayApiRegistration`，与现有业务服务入口相同。其他语言可按同一 JSON 契约发布；本轮没有新增其他语言的自动发布 SDK。开发试验可直接发布示例 JSON 并将 DataId 加入 Catalog，仍需配置 Traffic 才会启用。

## 7. 服务版本发布

服务启动时发布该版本的完整清单，并将 DataId 登记到 Catalog。通过发布工具预检并提交 Traffic，网关只加载 Traffic 引用的版本。需要回切时，将 Traffic 指回仍在运行的服务版本。

## 8. 验证记录

- 普通全量 Go 回归：参数/错误/Cookie/限流、灰度和动态路由、Dubbo 实际报文测试。
- 新增本机 HTTP 集成：原始请求响应、可信身份头、超时、SSE 首段及时发送及退出取消、WebSocket 帧双向传输与退出关闭、目标版本发现不回退。
- 新增配置测试：嵌套契约严格校验、共享 Java/Go 样例、未知组件/参数/阶段拒绝、组件有序执行、编译失败保留快照和在途方案。
- Java 公共契约与 gateway-support 验证包含十二个真实 API 的路由扫描、声明、序列化和发布；HTTP 贡献者启动发布另有测试。
- 全量 `-race` 仍会命中仓库已记录的 `dubbo-getty v1.4.10` 连接关闭竞争；不能宣称全量并发检查通过。其余测试可用 `go test -race -skip '^TestGenericInvocationOnDubboHessianWire$' ./...` 验证。
- 仓库基线缺失 `group-buy-market-user/pom.xml`；Java 验证在临时副本补齐该父 POM 后执行，没有改工作区这一状态。
- 已在隔离实例上跑通双版本 Java Dubbo 和 HTTP 测试服务的发现、调用和回切。未做完整商城集群压测。
