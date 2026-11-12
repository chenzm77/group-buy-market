# Go 网关的可观测接线

配置入口为 `otel/gateway.yaml`，由 Go 程序主动读取，不是 Java Agent 的 properties，不需要 Agent JAR，也不随 Nacos 配置热更新。它在 Nacos/Redis/Dubbo 创建之前初始化，启动阶段也使用统一日志。

```text
HTTP → otelhttp SERVER（网关新根）
       ├─ Redis CLIENT：redisotel Hook，不采集命令文本和 key
       ├─ Dubbo CLIENT：泛化调用入口 → 字符串 traceparent → Java Agent SERVER
       └─ slog.*Context(ctx) → traceId/spanId → JSON 控制台 + 可选 ES Bulk

Trace：OTLP/HTTP protobuf → Jaeger :4318/v1/traces
Metrics：Go runtime + HTTP + Redis → :9464/metrics ← Prometheus
日志：进程内异步 Appender → ES /_bulk；没有 OTLP Logs 或 Collector
```

## 启动与容器地址

从网关目录运行：

```text
go run ./cmd/gateway -config configs/bootstrap.yaml -observability ../deploy/observability/otel/gateway.yaml
```

容器运行编译好的二进制，将配置复制或挂载到指定位置，例如：

```text
/app/gateway -config /app/configs/bootstrap.yaml -observability /opt/otel/gateway.yaml
```

最终 Compose 环境变量（由 YAML 占位符读取）：

```text
OTEL_EXPORTER_OTLP_TRACES_ENDPOINT=http://jaeger:4318/v1/traces
GATEWAY_METRICS_ADDRESS=0.0.0.0:9464
LOG_ES_ENABLED=true
LOG_ES_URL=http://elasticsearch:9200/_bulk
APP_ENV=dev
LOG_LEVEL=INFO
```

ES Basic Auth 另配 `LOG_ES_USERNAME` / `LOG_ES_PASSWORD`；HTTPS 使用系统证书，不跳过验证、不跟随日志投递重定向。默认配置为本机 Jaeger、仅本机 Metrics、JSON 控制台，ES 投递默认关闭。`LOG_LEVEL` 使用 DEBUG/INFO/WARN/ERROR。

Prometheus 已加入 `gateway:9464`。这些容器需要处于可互访的内网；指标口独立于业务路由，不对公网开放。Jaeger 已改为容器内监听 `0.0.0.0`，宿主机端口仅映射回环或可信网络；仍使用原有内存存储，不代表已有生产持久化。本次不新增整套 Docker Compose。

## 三个边界

- 公网不可信：不接受外部 traceparent、tracestate、baggage，网关创建新 Trace。开发配置新根全采样，可通过 `OTEL_TRACES_SAMPLER_ARG` 设置 0～1 比例；不接受任意 sampler 名称。降低采样后日志仍可有 ID，但 Jaeger 不一定保留 Trace。
- Dubbo 传播：3.3.2 自带 Filter 注入 `[]string`，Java Agent 2.32.0 经 `RpcInvocation.getAttachment(String)` 读取文本。网关只在唯一泛化调用入口创建 CLIENT Span 并注入字符串传播字段，不直接复制 SERVER spanId，不同时开启 Dubbo 内置 OTel Filter，不改 Java 服务或 DTO。
- 日志尽力而为：ES 队列最多 1024 条，单条最多 16 KiB，每批最多 100 条或 250ms 一次，HTTP 超时 2 秒。满队列、部分失败或 ES 故障可能丢日志；不重试、不让请求等待 ES。stderr 最多每 30 秒报告累计丢弃/未确认量，不递归写入故障 Appender。退出最多等待 5 秒刷新。日志不能替代 Outbox/数据库。

## 日志内容

统一 `@timestamp/serviceName/environment/level/message`，有效 Context 时增加顶层 `traceId/spanId`。请求内使用 `InfoContext/WarnContext/ErrorContext`；启动和后台配置监听没有 Trace 很正常。异步入队前已固定 ID，不在发送 goroutine 中寻找“当前 Span”。

项目业务日志采用扁平字段，不使用 `Logger.WithGroup` 或 `slog.Group`。`Logger.With` 可以预先绑定约定字段，`contextHandler.WithAttrs` 立即派生底层 Handler；每条日志的链路 ID 通过克隆并追加到当前 Record 写入，不再临时派生 JSONHandler 或重放操作。`WithGroup` 仅保留 slog 标准转发语义，调用它也会把 Record 中的链路字段放入分组，不属于本项目的扁平日志约定。

每次请求一条完成摘要：已注册路径、HTTP 方法、状态、耗时、响应体字节数、选中的目标服务和版本；未知路径记 `unmatched`。`targetVersion` 来自路由选版结果，表示选中的后端服务版本，不表示该请求一定已经发起或成功完成 RPC。正常完成 INFO，客户端拒绝 DEBUG，5xx WARN；响应编码失败 ERROR。保留必要诊断日志，不记录请求/响应体、查询串、Cookie、Token、手机号、Session、Redis key、完整 RPC 参数或原始 SDK 错误；`error` 只输出 `errorType`。结构化错误字段使用 `errorCode/errorCategory/rpcMethod`，配置定位使用 `dataId`。

Java/Go 共用 UTC 每日索引 `gbm-app-logs-yyyy.MM.dd` 及七天保留策略，不伪造 goroutine ID。模板声明可检索字段，不要求每条日志填满。模板版本 3 新增 `targetService/targetVersion/errorCode/errorCategory/rpcMethod/dataId`，均为 `keyword`；沿用原有公共字段及其类型。启动地址、路由数量等辅助字段保留在 `_source`，不自动建立 mapping；新增检索需求时再显式添加。

首次初始化使用新模板即可；**已有 ES 的初始化脚本会跳过已有模板**，升级时需显式 PUT 更新模板，并为已有日志索引 PUT 新增 mapping；重跑初始化脚本不会自动迁移已有资源。新增 mapping 不会自动为旧文档补建这些字段的索引，需要查询历史字段时应另行重建历史数据。

第三方 SDK 自有的 Zap/文件日志不会自动变成 slog 请求日志，本轮不改它们的日志系统。

## 版本与验证

SDK / OTLP HTTP `1.47.0`；otelhttp / runtime `0.72.0`；Prometheus Exporter `0.69.0`；redisotel 与 go-redis 同为 `9.23.0`。依赖固定在 go.mod/go.sum，不与 Java Agent 的版本号强行对齐。

本地测试使用模拟 OTLP HTTP、ES Bulk、Redis 和真实 Dubbo-go/Hessian2 报文，检查父子 Span、字符串传播、日志关联、队列和退出刷新，不需要真实中间件。Java Agent 的 attachment 读取方式已核对，但不等于完成真实 Go → Java → Jaeger 跨进程验收。部署后还需检查 Prometheus Target 为 UP、Go CLIENT 是 Java SERVER 的父 Span，以及可按 traceId 查到两端日志。
