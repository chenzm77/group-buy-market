# OTel 配置与 User 试点

Go 网关采用 SDK + 埋点库，不使用 Java Agent。启动配置为 `otel/gateway.yaml`，接线、日志与容器环境变量见 [Go 网关说明](gateway.md)。Prometheus 已增加 `gateway:9464`；Jaeger 接收端/UI 改为容器内监听 `0.0.0.0`，宿主机端口只映射到回环或可信网络。以下保留 Java 服务试点的配置说明。

User 已完成 OTel Java Agent 试点验证。现已为全部 12 个业务服务准备独立的 Agent properties 配置；本轮只推广配置，不改业务代码、RpcUserContext、Dubbo Filter 或现有日志投递链路，不引入 Starter 或手动 SDK 初始化。

## 各服务的配置文件

`otel/` 下包含：`user.properties`、`auth.properties`、`goods.properties`、`inventory.properties`、`groupbuy.properties`、`order.properties`、`payment.properties`、`fulfillment.properties`、`refund.properties`、`search.properties`、`marketing.properties`、`media.properties`。

各文件沿用 User 试点的 Trace、Metrics 和日志关联策略，各自填写 `otel.service.name` 和 `service.version`。更新部署样例时，`service.version` 与该服务父 POM 的项目版本一致，配置测试会检查这项对应关系。启动对应服务的 JVM 时，使用同一版本的 Agent JAR，并通过 `-Dotel.javaagent.configuration-file=...` 指向该服务的文件。文件存在本身不会让 Agent 自动加载。

目前保留本机试点网络地址；最终 Docker Compose 部署时统一调整或通过环境变量覆盖。每个独立容器都可以使用内部指标端口 9464；若同一宿主机直接启动多个带 Agent 的 JVM，则需要分别覆盖指标端口。

这不代表已经完成各服务的实际链路验收。Prometheus 已配置全部 12 个业务服务的容器内网抓取目标；Docker 启动参数和网络接线留到最终部署时落实。

## 本次确定的形态

```text
User JVM 内的 OTel Java Agent
├── Trace ── OTLP/HTTP protobuf ──→ Jaeger :4318/v1/traces
├── Metrics ←─ Prometheus 抓取 ─── :9464/metrics
└── 日志事件的 trace_id/span_id ──→ 现有 Logback → ES
```

不加独立 OTel Collector。Metrics 这条路径使用 Agent 官方支持的 Prometheus Exporter，不走 OTLP 推送；不是自己写采集逻辑，也不需要 Actuator 或 Micrometer Prometheus Registry。

Agent 固定 **2.32.0**，对应官方发布所使用的 SDK **1.66.0**，不自动跟随 latest。现有 JAR 位于 `otel/agent/opentelemetry-javaagent-2.32.0.jar`，所有服务可以复用同一版本。

Agent 来自文末的官方 GitHub Release；无需恢复此前的下载、启动或测试辅助脚本。正式运行的核心是 Agent JAR 和对应服务的 properties。

## 配置放在哪里

`otel/<服务名>.properties` 是 **Agent 启动配置**，不是 Spring 配置。

Agent 在 Spring 启动之前初始化，所以不能指望 application.yml 或 Spring 后续从 Nacos 拉取的配置自动交给它。本次使用外部 properties 文件，通过 JVM 参数指定；以后 Docker 部署可以继续挂载此文件，或使用同名的 OTel 环境变量覆盖。

优先级：JVM `-D` 参数 > 环境变量 > properties 文件。文件里不使用 `${...}` Spring 占位符。

| 配置 | 这次的取值与意义 |
|---|---|
| `otel.service.name` | `group-buy-market-user`，Jaeger 中的服务名 |
| `otel.resource.attributes` | 项目、服务版本、dev 环境；不是每个请求的业务标签 |
| `otel.traces.exporter` | `otlp`，使用标准导出协议 |
| `otel.exporter.otlp.traces.protocol` | `http/protobuf` |
| `otel.exporter.otlp.traces.endpoint` | `http://127.0.0.1:4318/v1/traces`，注意必须带完整路径 |
| `otel.propagators` | `tracecontext,baggage`，跨进程传播遵循标准 W3C 上下文 |
| `otel.traces.sampler` | `parentbased_always_on`：试点的新根 Span 全采样，有父上下文则尊重父采样决定 |
| `otel.metrics.exporter` | `prometheus`，Agent 自己开一个只读指标 HTTP 端口 |
| `otel.exporter.prometheus.host/port` | `127.0.0.1:9464`，本机试点，不暴露到公网 |
| `otel.logs.exporter` | `none`，日志不再发送另一份 OTLP |
| `otel.instrumentation.logback-appender.enabled` | `false`，不用 OTel 日志导出 Appender |
| `otel.instrumentation.logback-mdc.enabled` | `true`，保留日志事件与当前 Span 的关联 |

这是试点采样配置，不是已经完成容量评估的生产采样策略。也不启用实验性参数、请求体、Dubbo 参数或 HTTP 敏感 Header 采集。

## JVM 启动参数

最终容器启动时，核心命令如下（路径是容器内的示例路径，并非现在已写好的 Dockerfile）：

```text
java -javaagent:/opt/otel/agent.jar -Dotel.javaagent.configuration-file=/opt/otel/user.properties -jar /app/user.jar
```

其他服务把配置路径和业务 JAR 换成自己的即可。Agent JAR 与 properties 可以复制或挂载到容器内；不以 IDEA 启动为前提。不要再同时引入另一套 OTel Starter/SDK 初始化。

日志继续采用上一轮约定：默认控制台；需要写 ES 时，在运行环境开启 `SPRING_PROFILES_ACTIVE=es-logs` 并配置 `LOG_ES_URL`，不需要修改 Agent 配置。

## Jaeger 和 Prometheus 需要怎样配合

本目录只是配置资产，不新增 Dockerfile/Compose，不自动启动中间件。

- `jaeger/jaeger.yaml`：参考官方 Jaeger **2.22.0** all-in-one 配置精简而来，开启 OTLP HTTP 接收、批处理、内存存储和查询 UI。用于本地试点，最多保留 10000 条 Trace，重启丢失；不把试点伪装为已完成持久化的生产部署。
- `prometheus/prometheus.yml`：每 15 秒分别抓取全部 12 个业务服务的 `9464/metrics`，使用 `user:9464`、`order:9464` 等 Compose 服务名。每个服务一个 job，job 名与 `otel.service.name` 一致；自动采集的 JVM 指标和手动注册的指标一起抓取，不需要指标清单。没有启用 Prometheus OTLP Receiver，也不需要 Remote Write。

这两个程序的工作目录均为项目根目录，配置文件通过启动参数指定：

```text
jaeger --config deploy/observability/jaeger/jaeger.yaml
prometheus --config.file=deploy/observability/prometheus/prometheus.yml
```

Jaeger UI：`http://127.0.0.1:16686`；Prometheus UI：`http://127.0.0.1:9090`。Jaeger 已改为容器内监听所有网卡，宿主机端口仅映射回环或可信网络；Prometheus 抓取配置面向 Compose 内网，并非本机多 JVM 的直接运行配置。

以后容器部署时，**不能原样照搬本机地址**：

- User 的 Jaeger endpoint 改为可访问的 Jaeger 容器名，例如 `http://jaeger:4318/v1/traces`，可用 `OTEL_EXPORTER_OTLP_TRACES_ENDPOINT` 覆盖。
- Jaeger 容器内 receiver/query 已监听 `0.0.0.0`；宿主机端口映射应限制在本机或可信网络。本机直接运行时可按需改回 `127.0.0.1`。
- Agent 要让容器外的 Prometheus 访问时，用 `OTEL_EXPORTER_PROMETHEUS_HOST=0.0.0.0`，并配置可信网络访问；不要将指标口开放到公网。
- Prometheus 和全部业务容器加入同一网络；Compose 服务名或网络别名采用 `user`、`auth`、`goods`、`inventory`、`groupbuy`、`order`、`payment`、`fulfillment`、`refund`、`search`、`marketing`、`media`，与现有 target 对齐。若改名，需要同步修改抓取地址。
- 本机单独试点时，可临时将相应 target 改为本机实际地址和端口；容器内的 `127.0.0.1` 只代表容器自身，不能用于访问另一个容器。
- 同一台宿主机上启动多个 User JVM 时，要给各实例不同指标端口，并分别配置抓取目标，不能抢占同一个 9464。

## 看什么才能确认接上

1. 启动日志出现 `opentelemetry-javaagent - version: 2.32.0`，没有导出器配置错误。
2. `http://127.0.0.1:9464/metrics` 返回指标文本，例如 JVM 内存、线程、GC 和 CPU 等 Agent 自动采集的数据。不是 Node/容器全量监控，也不凭空生成用户数等业务指标。
3. Prometheus Targets 中 `group-buy-market-user` 为 UP，查询 `up{job="group-buy-market-user"}` 为 1；可查看 `jvm_memory_used_bytes` 等基础指标。
4. 实际经过 Dubbo 网络调用 User 后，在 Jaeger 按服务名查到 RPC SERVER Span。User 的数据库操作是否产生子 Span，要用对应链路联调确认。
5. 这次请求执行期间的业务日志应带 traceId/spanId，能与 Jaeger 对上。启动、空闲定时线程等没有当前 Span 的日志没有 ID 是正常的。不要用 `MDC.get()` 是否有值来替代对日志事件的检查。

上游网关还没接入时，User 收不到上游追踪上下文，就只能先形成这段链路的根。以后网关和调用方同样接入 Agent，通过 Dubbo 的标准传播继续同一条 Trace，不需要把 x-gbm-trace-id 加回来。

当前 Dubbo 支持项主要是 RPC Span，不应把“有 Span”理解成“一定有接口 QPS/耗时 Metrics”。本次只要求基础自动指标，不增加自定义指标或手动 Span。

## 独立冒烟测试

现有 `UserOtelAgentSmokeTest` 不需要真实 MySQL、Redis、Nacos、Jaeger 或 Prometheus Server。它仅在测试 JVM 真正加载 Agent，并显式设置 `user.otel.agent.smoke=true` 时运行，不是业务服务启动的一部分。

测试 JVM 真正加载固定版本的 Agent，用 Dubbo TCP 直连调用现有 User RPC → Application → Domain，只 mock 数据仓储。检查：

- Dubbo attachment 自动携带 traceparent；业务日志的 trace_id 与收到的父上下文相同，SERVER span_id 与父 Span 不同。
- 不手动写 MDC，实际业务日志事件能自动取得 trace_id/span_id。
- 使用真正的 User Logback 配置和 ES Appender，模拟 ES 收到的业务日志文档具有同一组 traceId/spanId。
- 模拟接收端收到包含这次 Trace/Span 和服务名的 OTLP protobuf 请求。
- Agent 自己的指标端口返回 JVM 指标。

测试专用端口是 `14318`（假 OTLP）和 `19464`（Agent Metrics），应保持空闲；运行该测试还需覆盖 Agent 的 Trace endpoint、Metrics 端口，并关闭测试接收端的 JDK HttpServer 埋点。它们只用于测试，不修改正式配置。普通 Maven test 会校验全部 12 份 properties，并跳过需要 Agent 的冒烟测试。

这些检查不等于真实 Jaeger 已存储成功、Prometheus 已抓取成功，也不验证真实 JDBC/Redisson 的行为；部署/依赖具备后按上面的清单继续验收。

## 后续手动埋点的边界

User 目前没有需要自定义追踪传播的 Outbox，不为此先加 SDK 依赖。以后处理 Order Outbox 等自定义机制时，再引入 OTel API 保存/恢复完整传播上下文，仍复用 Agent 管理的 SDK，不建立第二套 Trace 系统。

## Order 自定义 Metrics 试点

Order 创建订单 RPC 另有三个手动 API 指标：调用次数、处理耗时、当前并发数。它们复用 Agent 的 SDK 和现有 Prometheus 端口，不增加业务状态统计或独立采集器。统计口径、代码入口和查询示例见 [order-metrics.md](order-metrics.md)。

## 官方依据

- [Agent 2.32.0 发布说明](https://github.com/open-telemetry/opentelemetry-java-instrumentation/releases/tag/v2.32.0)
- [该版本官方文件与校验值](https://github.com/open-telemetry/opentelemetry-java-instrumentation/releases/expanded_assets/v2.32.0)
- [Agent 配置来源和优先级](https://opentelemetry.io/docs/zero-code/java/agent/configuration/)
- [Java 导出器配置（OTLP、Prometheus）](https://opentelemetry.io/docs/languages/java/configuration/)
- [Agent 支持的框架](https://opentelemetry.io/docs/zero-code/java/agent/supported-libraries/)
- [Jaeger 2.22.0 官方 all-in-one 配置](https://github.com/jaegertracing/jaeger/blob/v2.22.0/cmd/jaeger/internal/all-in-one.yaml)
