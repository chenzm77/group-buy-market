# 其他项目如何接入网关

每个项目独立部署同一个 Go 可执行文件，使用自己的 Nacos Group、路由目录、Traffic、实例分组与认证配置。商城原有的 [bootstrap](../configs/bootstrap.yaml) 继续使用原有 DataId。两个新示例不需要 Java SDK、Dubbo 或 Redis。

| 项目 | 本地启动文件 | Nacos 配置目录 | 请求与上游 |
| --- | --- | --- | --- |
| 弹幕 | [live/bootstrap.yaml](live/bootstrap.yaml) | [LIVE](live/nacos) | `GET live.example/rooms/198/ws` → `ws://127.0.0.1:8001/ws/198` |
| Agent | [agent/bootstrap.yaml](agent/bootstrap.yaml) | [AGENT](agent/nacos) | `POST agent.example/v1/chat/completions` → `http://127.0.0.1:8002/chat/stream` |

## 验证示例

在 `group-buy-market-gateway` 下运行。测试会读取两套实际配置，用内存配置源代替 Nacos，启动本机 HTTP 上游和网关，检查 WebSocket 收发、SSE 实时输出、身份识别及业务 Cookie。测试不启动实际的弹幕或大模型服务。

```sh
go test -count=1 ./internal/httpapi -run 'Test(LiveExample|AgentExample|RateLimitPolicyHotReload)'
```

## 接入自己的服务

1. 在目标项目的 Nacos Group 中导入对应 `nacos/` 目录下的四个文件，文件名就是 DataId。`bootstrap.yaml` 留在网关本地。服务发布者写版本清单、登记 Catalog，运维方管理 Traffic。首次启用时先发布清单和目录，再启用流量。
2. 在网关所在环境设置 `UPSTREAM_URL` 或修改 `gateway.yaml` 的静态上游。示例通过 HTTP 访问本机，部署时改为网关实际能访问的地址。对外域名按需修改，已有版本的契约不能直接覆盖。
3. Agent 示例从环境变量 `AGENT_API_KEY` 读取独立生成的随机密钥，映射为用户 42。启动网关和运行预检时都需要配置，勿将真实密钥提交或写入路由清单。弹幕示例由上游校验自己的登录凭证、WebSocket Origin 和房间权限。
4. 从网关目录执行下列命令。两个网关的业务端口、监控端口和缓存目录相互独立，可分别启动。示例复用仓库的遥测配置，默认 Nacos 地址为 `127.0.0.1:8848`，另需能连接其 gRPC 端口。

```sh
go run ./cmd/traffic -config examples/live/bootstrap.yaml -file examples/live/nacos/traffic.json
OTEL_SERVICE_NAME=live-gateway GATEWAY_METRICS_ADDRESS=127.0.0.1:9465 \
  go run ./cmd/gateway -config examples/live/bootstrap.yaml

go run ./cmd/traffic -config examples/agent/bootstrap.yaml -file examples/agent/nacos/traffic.json
OTEL_SERVICE_NAME=agent-gateway GATEWAY_METRICS_ADDRESS=127.0.0.1:9466 \
  go run ./cmd/gateway -config examples/agent/bootstrap.yaml
```

预检工具默认只检查候选配置。发布方法见 [Traffic 发布与回切](../../deploy/nacos/GATEWAY-API.md#发布前检查与回切)。静态地址预检只校验地址格式和版本存在性，业务上游是否可用仍需实际请求验证。

## 配置边界

### 启动时读取的项目配置

- `authentication.provider` 默认 `session`，沿用商城的 Redis 会话与封禁校验。只有此模式保留商城专用的 Cookie 过滤与签发逻辑。
- `none` 只接受 `PUBLIC` 路由，应用自行认证。`api-key` 从 `X-API-Key` 识别用户，用 `authentication.api-keys` 配置正整数 ID 到密钥的映射，密钥长度 32 至 4096 字节，角色固定为 USER。受保护入口使用 `LOGIN`。网关过滤原始密钥，校验后只透传可信身份。换密钥需更新启动配置并重启。两个模式都保留应用自有的 `sessionId` 和 `refreshToken`。
- 一个部署使用一个认证提供方，灰度和权限校验共用本次识别结果。所有 HTTP 模式都移除客户端自报的 `x-gbm-*` 头。HTTP 后端只有在可信网关访问范围内才能信任这些头。
- 省略 `dubbo` 时不创建 RPC 客户端。省略 `redis` 时不能使用商城 Session 或 Redis 限流。`quota-namespace` 默认为 `gbm`，多个项目共用 Redis 时为各项目指定不同值。Session 项目还要隔离 Redis 会话数据。
- `http-upstreams` 是可选的服务名 → 版本 → HTTP(S) 地址映射。地址可使用 IP 或 DNS，不带路径和凭证。列出的服务完全使用静态表，缺失版本会被拒绝。其他 HTTP 服务按原有 Nacos 实例元数据 `serviceVersion` 发现。所有模式继续使用 Nacos 配置中心。

### 发布后不可变的接口契约

`host` 可省略，表示匹配任意域名。指定时使用小写域名，不含端口。按 HTTP 方法先匹配指定 Host，再尝试无 Host 的通用入口。每一层先查完整路径，再按路径段依次匹配字面量、`{name}`、末尾 `**`。相同结构、仅参数名不同的模板会被拒绝。

| 外部路径 | `backend.http.path` | 行为 |
| --- | --- | --- |
| `/rooms/{roomId}/ws` | `/ws/{roomId}` | 只捕获一个非空段 |
| `/agent/**` | `/**` | 去掉固定前缀 |
| `/agent/**` | `/v1/**` | 替换前缀，保留余下各段 |

动态路由只适用于 HTTP 后端，参数名和末尾通配符要在上游路径中完整保留。`**` 匹配零个或更多完整段。请只向外开放明确允许的路径范围。查询串保留，日志与指标记录模板。Dubbo 暴露固定路径，继续支持零参数或单 DTO。Java HTTP 服务可通过 `GatewayRouteContributor` 与 `GatewayBehavior.httpForward()` 发布。

`beforeInvoke` 的 `rate-limit.v1` 保留冷却与滑动窗口。`subject` 可选 `user`、`phone`、`ip`、`route`、`header`、`cookie`、`query`、`field`。后四种还要指定 `field`，例如 `"subject":"header","field":"X-Tenant"`。`field` 和 `phone` 只读 Dubbo 已解析的 DTO，HTTP 代理不提前读取请求体。`route` 按服务名、Host、方法和模板共享额度。`ip` 使用直接连接对端，经前置代理时统计的是代理地址。客户端能修改的字段适合做分组，不能代替登录身份。

### 可以热更新的 Traffic

服务级 `services` 的用户分桶与 Java RPC 一致。单个 HTTP 入口的 `routeOverrides[].canary` 还支持 `bucketBy` 取 `request`、`ip`、`header`、`cookie`，这时 `userIds` 填空数组。`request` 每次随机，其他方式按值稳定分桶。Header 与 Cookie 还要填写 `bucketName`，缺少有效值时走默认版本。非用户分桶只影响网关入口。长连接只在建立时选版。

下面给出 Traffic 中的两个独立可选片段。合入实际的 schema 2 配置时保留已有 `services` 和其他条目，只选择已发布的目标。示例假设两个版本的 live 服务都已就绪。

```json
{
  "routeOverrides": [{
    "host": "live.example", "httpMethod": "GET", "path": "/rooms/{roomId}/ws",
    "defaultTarget": {"serviceName": "live", "serviceVersion": "1.0.0"},
    "canary": {
      "target": {"serviceName": "live", "serviceVersion": "1.1.0"},
      "userIds": [], "percentage": 10, "bucketBy": "header", "bucketName": "X-Client"
    }
  }]
}
```

同一接口的一条 `gatewayPolicies` 可以覆盖超时和一个已声明的限流规则。调整商城登录限额时，仅需向 Traffic 加入下列片段。使用新字段前先升级读取 Traffic 的网关和 Java RPC 支持包。

```json
{
  "gatewayPolicies": [{
    "serviceName": "group-buy-market-auth", "httpMethod": "POST", "path": "/api/auth/login",
    "rule": "login", "limit": 3, "windowMs": 60000
  }]
}
```

`timeoutMs` 可单独设置，允许 1 至 300000 毫秒。策略按服务和入口覆盖匹配的生效版本，要求已声明相应插件。删除覆盖项即可恢复清单默认值。变更不会重置已有计数。无效的更新保留上一份有效快照，首次加载失败则停止启动。
