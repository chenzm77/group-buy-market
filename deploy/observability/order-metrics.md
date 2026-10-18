# Order 自定义 Metrics 试点

只在 `OrderServiceRpc.createOrder` 入口记录三个指标，不修改 TCC、订单事务或 MQ 流程，不增加自定义业务状态统计。

## 三个指标

| OTel 名称 | Prometheus 名称 | 含义 |
|---|---|---|
| `order.creation.requests` | `order_creation_requests_total` | 当前实例累计进入创建订单 RPC 方法的次数 |
| `order.creation.duration` | `order_creation_duration_seconds_count/sum/bucket` | 已退出调用的耗时分布，单位秒 |
| `order.creation.in_flight` | `order_creation_in_flight` | 当前实例已进入但尚未退出该方法的请求数 |

统计从 RPC 方法入口开始，包含身份校验、Sentinel 准入和同步 Application 调用；未登录、被限流、业务异常也计数并记录耗时。重试算新的调用，幂等返回也算调用；这些不是成功订单数。方法返回后进行的异步 Confirm 不在计时范围内，正在执行的调用也不会提前计入耗时直方图。

`in_flight` 不是数据库中 TRYING 流程数，不包含进程退出后仍需后台恢复的流程。所有指标都是进程内数据，重启后重新累计；Prometheus 保存此前抓取的历史数据。

不添加 userId、orderId、requestId、traceId 等标签，不为每个请求建立单独的指标序列。

## 代码如何配合

`trigger.observability.OrderCreationMetrics` 是一个 Spring 单例，初始化一次 Counter、Histogram、UpDownCounter：

1. `requestStarted()`：调用次数加一、当前并发数加一。
2. RPC 使用 `System.nanoTime()` 计算单调时钟耗时。
3. `finally` 调用 `requestFinished(seconds)`：并发数减一、记录耗时；原返回值和异常继续按原来的方式传播。

只引入 `opentelemetry-api`，版本跟随现有 Boot BOM。不初始化第二套 SDK，使用 `GlobalOpenTelemetry` 接到 Java Agent 的 Metrics 实现。未挂载 Agent、也未配置其他全局 SDK 时，API 默认不采集，不阻止下单。

沿用 `otel/order.properties` 的 Prometheus Exporter，从同一个 `:9464/metrics` 端口暴露 JVM 指标和这三个自定义指标，无需额外 Collector、Actuator 或统计任务。

直方图使用 0.005、0.01、0.025、0.05、0.1、0.25、0.5、1、2.5、5、10 秒的分桶建议，Exporter 还会提供正无穷桶。P95 是基于分桶的估算，不是逐次请求的精确耗时明细，也不是超过阈值就限流的配置。

## Prometheus / Grafana 看什么

`prometheus/prometheus.yml` 已包含全部 12 个业务服务的抓取目标，Order 使用 `order:9464`，job 名为 `group-buy-market-order`。部署时 Compose 的服务名或网络别名须与这些目标一致，业务容器需设置 `OTEL_EXPORTER_PROMETHEUS_HOST=0.0.0.0`；Order 的三个自定义指标会与 JVM 指标一起被抓取，无需额外登记。

每个实例近五分钟平均每秒调用次数：

```promql
sum by (instance) (rate(order_creation_requests_total{job="group-buy-market-order"}[5m]))
```

每个实例当前正在执行的请求数：

```promql
sum by (instance) (order_creation_in_flight{job="group-buy-market-order"})
```

每个实例近五分钟平均耗时，单位秒：

```promql
sum by (instance) (rate(order_creation_duration_seconds_sum{job="group-buy-market-order"}[5m]))
/
sum by (instance) (rate(order_creation_duration_seconds_count{job="group-buy-market-order"}[5m]))
```

每个实例近五分钟 P95 耗时，单位秒：

```promql
histogram_quantile(0.95,
  sum by (instance, le) (rate(order_creation_duration_seconds_bucket{job="group-buy-market-order"}[5m]))
)
```

没有已完成调用时，平均耗时/P95 可能显示无数据或 NaN，这是正常的；很短的并发尖峰也可能发生在两次抓取之间，不一定出现在并发曲线上。

## 验证范围

- 普通测试检查三个工具只创建一次、开始/结束的记录动作，以及成功、业务异常、身份失败、Sentinel 拒绝时均正确收尾。
- `OrderCreationMetricsAgentSmokeTest` 仅在 `order.otel.metrics.smoke=true` 时运行，需要测试 JVM 真正挂载 Agent。通过 Spring 注入真实 Metrics 组件和 RPC 类，mock 业务服务；访问真实 Agent Prometheus 端口验证累计值、两个并发调用、耗时分桶及各类退出后的并发归零。
- 冒烟测试默认指标端口 `19465`，需设置 Agent 的 `otel.exporter.prometheus.port=19465`；如更换，同时设置测试属性 `order.otel.metrics.port`。不启动真实 Nacos、数据库、Prometheus 或 Grafana，因此不代表最终部署的看板已经验收。
