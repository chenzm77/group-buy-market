# User 服务：Elasticsearch Appender 试点

这次只改 User，不推广其他服务，不引入 Kafka、Logstash、Filebeat，不新建生产代码类。

```text
log.info / log.error
→ Logback 的 ElasticsearchAppender
→ 后台线程调用 ES /_bulk
→ gbm-app-logs-当天UTC日期
```

原来的控制台输出一直保留，不添加本地日志文件。普通启动仍只打控制台；开启 `es-logs` profile 才启用 ES 投递，避免开发时没有 ES 却不断报连接错误。

## 审核入口

- `group-buy-market-user-app/pom.xml`：仅本服务增加 `com.agido:logback-elasticsearch-appender:4.0.0` 运行时依赖。
- `group-buy-market-user-app/src/main/resources/logback-spring.xml`：唯一的日志装配入口，包含控制台和 ES Appender 配置。
- 同目录 `application.yml`：ES 地址、账号、密码、环境名，以及正常退出时关闭日志组件的开关。
- `deploy/nacos/configs/services/group-buy-market-user.yaml`：同步保存同一组启动配置，不包含实际密码。
- `group-buy-market-user-trigger/src/test/java/com/github/chenzm77/user/trigger/logging/UserElasticsearchLoggingTest.java`：实际加载 XML，向本机模拟 ES 的 HTTP 端点发送 Bulk 请求的测试。

## 怎么开启

先对目标 ES 执行已经准备好的 `deploy/elasticsearch/init-elasticsearch.sh`，让公共日志模板和七天保留策略就绪。

在 IDEA 的运行配置中设置环境变量：

```text
SPRING_PROFILES_ACTIVE=es-logs
LOG_ES_URL=http://127.0.0.1:9200/_bulk
APP_ENV=dev
```

如果已有其他 Spring Profile，将 `es-logs` 追加进去，例如 `dev,es-logs`，不要覆盖已有 Profile。也可以使用启动参数 `--spring.profiles.active=es-logs`。

启用 ES 鉴权时额外提供 `LOG_ES_USERNAME` 和 `LOG_ES_PASSWORD`。不要把密码写进仓库或拼进 URL。这里只配置 HTTP Basic；HTTPS 使用 JVM 正常的证书信任机制，自签证书的 truststore 需要部署时提供，不跳过证书校验。

`LOG_ES_URL` 是完整的 Bulk 地址，必须包含 `/_bulk`，不是 ES 主机地址。在容器中应改为 ES 的容器服务名。日志配置在启动时读取，不承诺 Nacos 修改后动态重载；普通配置中心的完整接入不属于本次改动。

## ES 收到什么

例如普通业务代码：

```java
log.info("用户资料更新成功，userId={}", userId);
```

ES 收到的文档类似：

```json
{
  "@timestamp": "2026-10-14T21:00:00.000+08:00",
  "message": "用户资料更新成功，userId=1001",
  "serviceName": "group-buy-market-user",
  "environment": "dev",
  "level": "INFO",
  "logger_name": "com.github.chenzm77.user...",
  "thread_name": "DubboServerHandler..."
}
```

目标 Index 为 `gbm-app-logs-2026.10.14`。日期按事件时间、UTC 切日，不依赖服务部署机器的默认时区；午夜之后产生的日志进入下一日索引。写入时缺少 Index 则由 ES 根据公共模板创建，账号权限和自动创建设置仍需满足初始化器文档的约定。

异常使用 `log.error("处理失败", exception)`，异常堆栈写入独立的 `stack_trace` 字段，JSON 会转义换行，不把堆栈拆成多条日志。

只从 MDC 白名单提取 `traceId`、`spanId`、`requestId`、`orderId`、`userId`。当前不主动生成或传播这些标识；MDC 没值时就不输出字段。本次不实现链路追踪，也不修改业务日志埋点。普通日志正文仍需业务代码自己避免打印验证码、Token、密码等敏感信息。

## 为什么这样配置

| 配置 | 值 | 意义 |
|---|---|---|
| `operation` | `index` | ES 自动分配日志文档 ID；可能重复，不做严格去重 |
| `connectTimeout` | 1000 ms | 建立连接的超时 |
| `readTimeout` | 2000 ms | 单个 HTTP 请求的超时 |
| `shutdownTimeout` | 3000 ms | 正常停机时最多等待后台发送线程三秒，不保证剩余日志全部送达 |
| `sleepTime` | 250 ms | 后台事件队列为空时的检查间隔，不等于严格“每 250ms 发一批” |
| `maxBatchSize` | 100 条 | 每轮最多取出多少个事件进行序列化；重试积压时实际 Bulk 请求可能包含更多事件 |
| `maxQueueSize` | 1048576 字符 | 序列化后发送缓冲的近似阈值，不是 1MB 总内存上限 |
| `maxRetries` | 2 | 没有新日志时的发送尝试上限；有新事件会重置组件的计数，不是整个生命周期只尝试两次 |
| `maxMessageSize` | 16384 字符 | 限制 message 正文长度；不等于限制整条 JSON 或异常堆栈的长度 |

本组件自己异步发送，故不再套一层 `AsyncAppender`。失败信息直接走 Logback 内部状态和 stderr，不重新通过业务 logger 写入，避免“发送日志失败 → 又发送一条失败日志”的循环。

## 必须知道的组件边界

这不是强可靠日志投递：进程崩溃、关闭超时、缓冲溢出、永久性的 Mapping/权限错误都可能丢日志，通信结果未知时也可能重复。HTTP 200 中逐条失败的 Bulk 结果由组件检查，不能把 HTTP 200 当成全部成功。

**特别注意：这个版本内部待序列化的事件队列是 `ConcurrentLinkedQueue`，没有严格容量限制。`maxQueueSize` 只约束序列化后的发送缓冲，不能承诺在持续高日志量、ES 长时间故障时整个 JVM 的日志内存始终有界。** 本次不偷偷加入自研队列或修改第三方源码；这份样板仅按当前小流量学习/演示目标接入，不代表已经验证高负载、长时间故障场景。审核后再决定是否推广。

## 依赖取舍与验证范围

使用维护分支的 4.0.0，不使用停更的 internetitem 原版。项目原有 Spring Boot 3.5.16、Logback 1.5.34 和 Jackson 2 均没有升级。

4.0.0 额外使用 `tools.jackson` 包名的 Jackson 3.2.2，与现有 `com.fasterxml.jackson` 的 Jackson 2 并存，不替换业务序列化器。普通 Appender 不使用 `StructuredArgsElasticsearchPublisher`，因此排除了其额外引入的 `logstash-logback-encoder`。本次不使用该组件的 StructuredArgs 扩展。

上游构建基线是 Logback 1.6；我们保留现有 1.5，通过本项目的实际 XML/HTTP 测试验证本次用到的路径，不把未测试的全部扩展功能也宣称兼容。

测试不依赖 MySQL、Nacos 或真实 ES，覆盖：默认只输出控制台、真实 Bulk JSON/日期索引/MDC 白名单、异常堆栈、Basic 认证、打印日志不等待 HTTP 响应、HTTP 200 中的逐条永久失败、ES 503 时空闲重试停止。真实 ES 的鉴权、模板和生命周期联调仍留到启动 ES 后验证。

参考：[组件维护仓库与兼容说明](https://github.com/agido-malter/logback-elasticsearch-appender)、[ES Bulk API](https://www.elastic.co/docs/api/doc/elasticsearch/operation/operation-bulk)。
