# 项目日志约定与 ES 接入

Go 网关使用 `slog` JSON + OTel Context 关联 + 有界异步 ES Bulk，配置在 `deploy/observability/otel/gateway.yaml`。与 Java 共用日期索引、traceId/spanId 字段和保留策略，接线与边界见 [网关可观测说明](../observability/gateway.md)。以下主要说明 Java 服务的 Logback 配置。

12 个业务服务使用同一套配置：各自 App 模块引入 ES Appender，资源目录保存 `logback-spring.xml`，依赖版本由根 POM 统一管理。没有新增日志框架、拦截器或业务包装层。

## 如何开启

默认 INFO 级别，只输出到控制台，不要求本地有 ES。不创建本地日志文件。

需要投递到 ES 时，在服务启动环境中设置：

```text
SPRING_PROFILES_ACTIVE=es-logs
LOG_ES_URL=http://127.0.0.1:9200/_bulk
APP_ENV=dev
```

已经使用其他 Profile 时追加，例如 `dev,es-logs`，不要覆盖原有 Profile。容器环境以后改为可访问的 ES 服务地址。`LOG_ES_URL` 必须包含 `/_bulk`。

需要 HTTP Basic 鉴权时额外设置 `LOG_ES_USERNAME`、`LOG_ES_PASSWORD`；仓库只保存占位符。HTTPS 沿用 JVM 的证书信任配置，不跳过证书校验。

本地 application.yml 和 deploy/nacos 的各服务主配置中都保存了这组参数。这里只同步配置资产，不新增 Nacos 配置加载机制，也不承诺日志配置的动态热更新。

排查某个服务时，只给业务包临时开启 DEBUG，例如：

```yaml
logging:
  level:
    com.github.chenzm77.order: DEBUG
```

将 `level` 合入已有 `logging` 节点；不要再创建重复的 YAML 根节点，也不要给整个 root 打开 DEBUG。项目不新增 TRACE 日志。

## 各级别放什么

| 级别 | 放置内容 | 例子 |
|---|---|---|
| INFO | 重要正常业务事件和处理结果 | 下单提交、库存预占、支付成功、成团、发券、履约流转、索引重建 |
| DEBUG | 查询摘要、幂等重用、旧版本忽略、并发 no-op | 查询标识及数量、重复回调不再变更状态 |
| WARN | 可恢复故障、重试、协议冲突、安全拒绝或降级 | Outbox 重试、对账暂时保留预占、支付验签失败 |
| ERROR | 系统故障或必须关注的不一致 | 原有 RPC 异常边界、定时任务失败、创建决策已提交但订单缺失 |

不要求每个类凑齐四种级别。保留原有系统异常边界，正常查询不刷 INFO，不逐层重复记录同一件事，不打印每个方法的进入退出。

新增业务日志采用固定事件名和参数占位符：

```text
event=order.creation.committed orderId=123 userId=456
event=order.state_change.staged orderId=123 from=CREATED to=WAIT_SHIP
event=marketing.draw.none.staged userId=456 lotteryActivityId=789
```

`staged` / `handled_in_tx` / `applying_in_tx` 明确表示当前仍可能处在外层事务中，不能凭这一行断言事务最终提交；`handled` 只表示调用已处理，也可能是幂等返回。不增加事务回调或额外持久化来制造“绝对可靠的业务审计日志”。

业务关联标识只记录必要的内部 ID、状态、版本、数量。不要打印整份 DTO、实体、MQ 消息、手机号、姓名、地址、验证码、Session、Token、Cookie、签名 URL、支付表单或渠道原始响应。短信 SDK 错误原文可能夹带手机号，因此该边界只记录错误类型及可用的供应商请求标识；其他现有系统异常边界保留堆栈。

## 投递格式和边界

```text
业务日志 → Logback ElasticsearchAppender → 后台批量 HTTP /_bulk → ES
```

按 UTC 日期写入 `gbm-app-logs-yyyy.MM.dd`，所有服务共用已有日志模板与七天保留策略，靠 `serviceName` 区分服务。ES 初始化仍使用现有 `deploy/elasticsearch/init-elasticsearch.sh`，本次不改模板、索引、保留策略或部署方式。

文档包含时间、级别、服务、环境、Logger、线程、消息和异常堆栈。读取标准 OTel 日志上下文字段 `trace_id` / `span_id`，输出为现有 ES 模板中的 `traceId` / `spanId`。没有上下文时不伪造 ID；这不等于本次已完成 Agent 或 Outbox/MQ 的追踪传播。

MDC 不会整包导出，仅显式读取白名单字段。消息中的 `orderId=...` 等文本不会自动变成顶层 JSON 字段；顶层 requestId/orderId/userId 只有调用方实际提供对应 MDC 时才有值，本次不增加业务 MDC 机制。

Appender 自带异步线程，不再套 AsyncAppender。保留控制台，ES 投递设置了连接、读取、退出超时及重试参数，但它不是可靠消息系统：ES 长期不可用时可能丢日志、重发或增加内存占用；`maxQueueSize` 不是整个待发送队列的硬内存上限。日志不能替代数据库和 Outbox 的业务事实。

## 验证

User 的 `UserElasticsearchLoggingTest` 逐个加载 12 个服务的真实配置，使用本机模拟 Bulk HTTP 端点检查默认控制台模式、启用 ES 后的四种级别、服务名、日期索引、异常堆栈、trace/span 映射与 MDC 白名单。User 和 Auth 还验证实际业务日志的级别、敏感数据边界及原有返回/异常行为。

这些测试不需要真实 ES，也不等于验证过真实 ES 集群或 OTel Agent 的运行效果。
