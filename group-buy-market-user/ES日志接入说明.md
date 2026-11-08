# User 服务：Elasticsearch Appender 接入说明

User 最初作为试点，现已按相同机制推广到全部 12 个业务服务。全项目的开启方式、级别和敏感数据约定见 [项目日志说明](../deploy/logging/README.md)。不引入 Kafka、Logstash、Filebeat。

```text
log.info / log.error
→ Logback 的 ElasticsearchAppender
→ 后台线程调用 ES /_bulk
→ gbm-app-logs-当天UTC日期
```

原来的控制台输出一直保留，不添加本地日志文件。普通启动仍只打控制台；开启 `es-logs` profile 才启用 ES 投递，避免开发时没有 ES 却不断报连接错误。

## 审核入口

- `group-buy-market-user-app/pom.xml`：引入 `com.agido:logback-elasticsearch-appender:4.0.0` 运行时依赖；版本和编码器排除项由根 POM 统一管理。
- `group-buy-market-user-trigger/src/main/resources/logback-spring.xml`：唯一的日志装配入口，包含控制台和 ES Appender 配置。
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
  "thread_name": "DubboServerHandler...",
  "traceId": "4bf92f3577b34da6a3ce929d0e0e4736",
  "spanId": "00f067aa0ba902b7"
}
```

目标 Index 为 `gbm-app-logs-2026.10.14`。日期按事件时间、UTC 切日，不依赖服务部署机器的默认时区；午夜之后产生的日志进入下一日索引。写入时缺少 Index 则由 ES 根据公共模板创建，账号权限和自动创建设置仍需满足初始化器文档的约定。

异常使用 `log.error("处理失败", exception)`，异常堆栈写入独立的 `stack_trace` 字段，JSON 会转义换行，不把堆栈拆成多条日志。

上例的 `traceId`、`spanId` 仅在日志事件有关联的有效追踪上下文时出现。配置只从 MDC 白名单提取追踪和业务标识，映射如下：

| 日志事件的 MDC 键 | ES 文档字段 | 来源 |
|---|---|---|
| `trace_id` | `traceId` | OTel Agent 的 Logback 上下文关联 |
| `span_id` | `spanId` | OTel Agent 的 Logback 上下文关联 |
| `requestId` / `orderId` / `userId` | 同名字段 | 原有业务 MDC；OTel 不会自动替业务填写 |

控制台同样读取 `%X{trace_id}`、`%X{span_id}`。没有追踪上下文时（例如部分启动日志），控制台的两个值为空，ES 文档省略两个字段，不伪造 ID，也不回退读取旧的 `traceId`、`spanId` MDC 键。

本服务采用 Java Agent 接入：Agent 负责在日志事件中关联当前 Span，不需要业务代码手动 `MDC.put`，也不需要额外引入 OTel Logback 包装 Appender。现有 ElasticsearchAppender 继续负责日志投递。Agent 尚未加载、相关埋点被禁用或没有有效上下文时，仅修改 XML 不会自动产生追踪信息。

日志仍直写 ES，不通过 OTLP 投递；后续 Agent 启动配置应设置 `OTEL_LOGS_EXPORTER=none`，避免额外开启另一条日志导出通道。该设置不等于关闭 Logback 的追踪上下文关联。

公共日志模板已将 `traceId`、`spanId` 定义为 `keyword`，本次没有改变 ES 字段名称或类型，故不需要修改模板、重建索引或调整已有查询。本次只适配日志输出；完整的 Agent 启动与链路联调另行落实，不修改业务日志埋点。普通日志正文仍需业务代码自己避免打印验证码、Token、密码等敏感信息。

## 为什么这样配置

### 业务日志放在哪里、用什么级别

User 的业务结果日志放在处理业务的领域 Service 中，RPC、Application、Repository 不再逐层重复打印同一次成功。现有 RPC 异常 Filter 继续集中记录未知系统故障及原始异常堆栈；本次没有修改异常转换机制，也没有增加日志 AOP 或公共日志框架。

| 级别 | 使用原则 | User 中的例子 |
|---|---|---|
| `TRACE` | 极细的内部诊断过程，通常关闭；不是“有 traceId 的日志” | 本轮不新增 |
| `DEBUG` | 排障时才需要的查询摘要、正常分支细节 | 查询用户/地址、批量查询数量、创建用户时复用已有用户 |
| `INFO` | 正常且值得追溯的业务状态变更 | 新建用户、修改资料、添加/修改/删除地址、设置默认地址 |
| `WARN` | 异常迹象、恢复或兜底分支，尚不能简单当作一次系统崩溃 | 写入未影响任何记录、唯一键冲突但回查不到用户、已有的号段预取失败转同步获取 |
| `ERROR` | 本次操作遭遇未处理的系统故障，需要排查 | 已有 RPC 异常 Filter 中的数据库等未知异常、框架/传输失败 |

常规业务拒绝（用户不存在、地址不存在、会话过期等）不因为抛出了 `AppException` 就统一打印 ERROR。并发创建用户成功回查到已有用户，是正常收敛分支，记 DEBUG；原来这里直接打印手机号和数据库异常的 WARN 已删除，数据库重复键异常正文也可能含手机号。

格式采用固定事件名加必要的标识，使用 SLF4J 占位符，不拼接整个 DTO/Entity：

```java
log.info("event=user.address.updated userId={} addressId={}", userId, addressId);
```

`traceId`、`spanId` 由日志配置和 Agent 关联，不在每条日志里手动重复拼接。手机号、收货人、地址详情、头像 URL、Token 和请求/响应全文不作为业务日志内容；批量操作只记录数量，不展开用户列表。未知系统故障仍需要堆栈，异常文本本身也可能包含敏感内容，因此不能把“没有直接打印 DTO”视为所有第三方异常都天然脱敏。[OWASP 日志建议](https://cheatsheetseries.owasp.org/cheatsheets/Logging_Cheat_Sheet.html)

默认保持 INFO，查询 DEBUG 不会输出。排障时可通过 Spring Boot 参数仅打开本服务业务包：

```text
--logging.level.com.github.chenzm77.user=DEBUG
```

排查结束恢复 INFO，不必把所有框架和每条 SQL 都切到 DEBUG。耗时和调用层级优先看 Trace，不为每个方法增加“开始/结束”日志。

日志只观察现有行为：Repository 返回 false 时记 WARN，不伪造成功日志，也不新增抛异常或改变原返回。它不是可靠审计流水，不保证与数据库事务原子一致；如果后续把操作包进更外层事务，提交前的日志也不能当作最终提交凭证。

### Appender 参数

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

测试不依赖 MySQL、Nacos 或真实 ES，覆盖：默认只输出控制台、OTel MDC 键到控制台和 ES 的映射、旧追踪键不会被误用、无追踪上下文时不输出 ES 追踪字段、真实 Bulk JSON/日期索引/MDC 白名单、异常堆栈、Basic 认证、打印日志不等待 HTTP 响应、HTTP 200 中的逐条永久失败、ES 503 时空闲重试停止。测试手动设置 OTel 约定的 MDC 键以验证输出配置，不代表已经验证 Agent 从真实 Span 注入日志的路径；后者需要实际加载 Agent 后联调。真实 ES 的鉴权、模板和生命周期联调仍留到启动 ES 后验证。

`UserBusinessLoggingTest` 另行验证真实领域服务的业务日志：写操作 INFO、读操作和幂等复用 DEBUG、异常分支 WARN、不打印个人信息和重复键异常正文、异常不被吞掉、写入返回 false 时不谎报成功。该测试使用模拟 Repository，不代表已完成真实数据库和事务场景验证。

参考：[组件维护仓库与兼容说明](https://github.com/agido-malter/logback-elasticsearch-appender)、[ES Bulk API](https://www.elastic.co/docs/api/doc/elasticsearch/operation/operation-bulk)。
