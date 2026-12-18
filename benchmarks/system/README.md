# 拼团商城系统压测

[本轮结论与异常](../results/system/README.md) · [实测指标表](../results/system/metrics.md) · [上一轮独立组件实验](../README.md)

## 运行

从仓库根目录运行。需要本机 Docker Compose、Python 3.9+、Java 21、Maven、Go 1.26.5 和 OpenSSL。首次构建需要拉取镜像和依赖。本轮在 Apple M5、16 GiB、Docker 可用约 7.75 GiB 的机器上执行。压测端与服务共享资源。不要同时启动两轮。

```bash
./benchmarks/bench all
```

|命令参数|目的|
|---|---|
|`original`|直接构建当前 Java 源码，检查订单提交事件和超时取消命令是否已发送，以及三个 TCC 分支是否已确认。任一检查失败即退出。|
|`smoke`|快速验证启动、预热、鉴权、库存与团位竞争、跨库对账、灰度切换。|
|`core`|七服务组。运行详情和下单对照、并发竞争、鉴权、流量切换、停 Broker、强杀 Order 与恢复。|
|`tune`|使用干净的七服务环境对比拼团线程数 48 和 112。|
|`full`|十二服务组。运行 ES、混合压力、支付与履约、退款竞争，再等真实拼团付款期限结束后检查释放结果。|
|`all`|依次运行 original、core、tune、full，阶段间销毁隔离环境，最后从原始样本生成报告。|
|`status`、`down`|查看或清理当前工作区生成的压测栈。down 会删除此栈的测试数据卷。|
|`report`|校验已存档的样本并重新生成指标表。也可在其后传入某轮结果目录的绝对路径。|

每轮输出到启动时打印的 `benchmarks/.work/run-system-*`，包括环境、按场景划分的日志、CSV 压缩样本、JSONL 统计和 Markdown 报告。失败会停止后续实验，退出时尝试保留容器诊断日志并清理该轮栈。诊断日志可能包含模拟会话或签名数据，不要直接公开。启动 MySQL 的最初几秒可能出现连接拒绝，程序会继续等待就绪。压测副本、密码和临时渠道密钥保留在 Git 忽略的 `.work`。

之前的 `bash benchmarks/run.sh all` 仍负责独立组件对照，包括缓存失效并发回源、慢查询过期回填、库存 Try/Cancel 冲突和网关短响应基准。它与这里的系统测试使用不同的工程和数据，单独执行。

## 环境和数据

- [lab.py](lab.py) 生成独立 Compose 项目，仅网关和 Nacos 使用随机回环端口。使用临时数据库、独立 Redis、Nacos、单 Broker RocketMQ 和单节点 Elasticsearch。故障脚本只对这里生成的 Order 和 Broker 执行操作。
- [seed.py](seed.py) 和 [seed.sql](seed.sql) 从仓库 DDL 初始化数据库，生成 10 万 SPU、20 万 SKU、3 万模拟用户和券。库存准备前 301 个商品，活动覆盖前 100 个。合成会话直接写入 Redis，不会发短信。ES 根据仓库模板批量写入 10 万文档，测量查询，不包含全量建索引过程。
- 核心组运行 Auth、User、Goods、Inventory、GroupBuy、Marketing、Order。全量组另加 Search、Media、Payment、Fulfillment、Refund。核心组 JVM 堆上限 256 MiB，全量组 180 MiB 且限制编译层级。每 JVM 可见 2 个处理器，Hikari 池上限 12，Dubbo 线程配置 48，消费端重试配置 0，网关 GOMAXPROCS 为 3。使用测试专用 Sentinel 开关与采样配置。具体环境见每次的 environment.txt 和 [lab.py](lab.py)。
- [build.sh](build.sh) 将 Java 模块复制到临时构建目录，Go 网关从原工程构建。除 original 外，[instrument.py](instrument.py) 仅在测试副本中加入串行、阻塞对照和故障注入开关。各组均使用仓库中的 Topic、Media 表结构和 Redis 配置。original 也使用隔离的环境配置。
- 支付采用临时商户和渠道密钥。真实 SDK 创建表单并校验模拟通知，[channel.go](channel.go) 在 Docker 内响应退款查询与退款。渠道账本仅存于内存。媒体只验预签名，不连接真实 OSS。

## 数据怎么看

**性能。** [perf.py](perf.py) 使用固定并发闭环。商品详情在 16 并发按轮换顺序测试串行等待、并行后阻塞、现有异步返回，三轮各 4 秒。再升至 48、96 并发并回落。下单使用 10 并发，每轮 120 个独立用户，比较顺序和并行 Try。订单接口耗时不包含后续异步确认。首次预热另记。对照开关检查自身也有少量开销。

**正确性。** [client.py](client.py) 检查商品 ID、SKU 数、活动、拼团统计、库存与券可用性。详情缺项会降低有效吞吐，即使 HTTP 是 200。[checks.py](checks.py) 检查三个分支、订单金额与归属、库存与额度守恒、团成员和认证结果。审计 groups 依次为流程状态、库存状态、券状态、团位状态、有券、拼团、流程数、订单数、金额或用户不符数。pending 是当时的订单 Outbox 待发数量。

**可恢复性。** [faults.py](faults.py) 在三个 Try 完成而订单未提交时暂停两个特定请求并强杀实例。另一实例接收同请求重试，比较订单号、报价摘要与持有者。另一单不重试，等待扫描取消。为缩短试验，租约为 6 秒、决策期限为 25 秒。另一次试验停止 Broker，观察消息由 PENDING 变成 SENT，并核对各分支。

**流量治理。** [traffic.py](traffic.py) 通过真实 Nacos 发布第二份带不同响应头的路由清单，在 500 个用户上核对分桶、重复访问和切换结果。两份清单指向同一个 Java 实现，只验证网关选路与配置更新。切换期间的吞吐使用新连接，不应和业务接口吞吐横向比较。

**持续流量和交易闭环。** [mixed.py](mixed.py) 按计划每 10 毫秒发起一次请求，24 个工作线程，按 10 秒分窗。每 20 次请求按固定比例重复，完整运行 120 秒。记录容器 CPU、内存、进程数。随后 [lifecycle.py](lifecycle.py) 走签名支付回调、成团、发货、收货、取消与退款。[shiprace.py](shiprace.py) 令发货延后 0、25 或 150 毫秒，与退款抢同一订单。states 依次为订单、履约、库存、支付、退款。最后 [expiry.py](expiry.py) 检查混合流量的 600 笔未付款订单是否已释放资源。
