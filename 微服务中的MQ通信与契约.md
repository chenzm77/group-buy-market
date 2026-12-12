# 微服务中的 MQ 通信与契约

我当初研究完 Kafka 和 RocketMQ，卡在一个很朴素的问题上。既然 Dubbo 也能返回 `CompletableFuture`，调用线程立刻就能继续，那我引入消息队列，多出来的那一跳到底替我做了什么？

把下游停机这个情况放进去，答案就具体了。**普通异步 RPC 给我一个等待远程调用结果的句柄。持久化 MQ 给我一个交接点，下游此刻没在运行，已经交接的工作也可以留着，等它恢复后再做。** 这个区别决定了系统要在哪一步给结果、接下来由谁负责，以及失败以后从哪里继续。 [Dubbo 异步调用](https://dubbo.apache.org/en/overview/mannual/java-sdk/tasks/framework/async/) · [RocketMQ 消费进度](https://rocketmq.apache.org/docs/featureBehavior/09consumerprogress/)

## 一、先推演下游停机时会发生什么

假设 Order 想让 Inventory 做一件事。

- **用 Dubbo 异步 RPC。** Order 发起调用，拿到一个 `Future`。线程可以去做别的事，结果或错误回来后仍然交给这次调用。Inventory 不可用时，调用可能失败或超时。Order 如果希望恢复后接着做，就得有地方记录这件事还需要处理，并且安排后续重试。单靠内存里的 `Future`，Order 进程重启后也接不上这次回调。 [Dubbo 异步调用](https://dubbo.apache.org/en/overview/mannual/java-sdk/tasks/framework/async/)
- **用持久化 MQ。** Order 向 Broker 交付消息。Broker 可以先接收并按配置保存，Inventory 恢复后再继续消费。RocketMQ 按消费者组维护进度，同一组的实例可以分摊工作，替换实例后也可以从保存的进度继续。这里的前提是消息已按所需的可靠性级别写入，而且仍在保留期限内。 [RocketMQ 消费者组](https://rocketmq.apache.org/docs/domainModel/08consumergroup/) · [RocketMQ 消息存储与清理](https://rocketmq.apache.org/docs/featureBehavior/11messagestorepolicy/)

这也解释了为什么「RPC 是推，MQ 是拉」说得还浅了一层。直接调用也能限流，Broker 也有不同的投递方式。**真正起作用的是两侧之间有一份可恢复的待处理工作，而且接收、保存和执行可以分别推进。** 用数据库任务表、调度器和 RPC 也能做出类似效果。这时跨进程恢复的能力来自任务表和调度机制，RPC 负责最后那次调用。

## 二、解耦、削峰和异步之间是什么关系

我以前把因果链写成「为了解耦引入 Broker，于是必然削峰，异步是必付的延迟」。现在我会把这三个词分别落实到可观察的事情上。

**解耦首先是时间上的。** 发送方交接消息、处理方开始工作，可以发生在不同时间。Goods 短暂重启时，Order 仍然可以发布已发生的订单事实。两边依然依赖同一份消息契约，系统也要承担 Broker 的可用性和存储容量。这是把两边必须同时在线的要求放松了。

**削峰需要积压能存下来，而且消费速度受到控制。** 一秒来了 1,000 条消息，消费者稳妥的处理速度是每秒 100 条，剩下的先排队，消费端按自己的能力推进。如果此后流量回落，积压才能慢慢消掉。如果之后一直每秒进 150 条，积压还是会每秒增加约 50 条，最后会碰到等待时间或者容量上限。选了 MQ，仍然得回答「能积压多少、最多允许等多久」。 [RocketMQ 消息存储与清理](https://rocketmq.apache.org/docs/featureBehavior/11messagestorepolicy/)

**异步说的是哪一步可以先结束，延迟说的是下游多久能做完。** 生产者完全可以同步等 Broker 的发送确认，然后先结束自己的步骤，下游随后处理。队列空闲时，消费可能很快。真正的业务取舍是，上游此刻能承诺到哪一步，以及业务能容忍多晚看到结果。 [RocketMQ 的同步与异步发送](https://rocketmq.apache.org/docs/4.x/introduction/02whatis/)

## 三、我现在怎么比较 RPC、Event 和 Command

RPC 描述调用方式，Command 描述业务意图。同一个「请 Inventory 确认库存」的命令，可以通过 RPC 方法发过去，也可以作为一条 MQ 消息发过去。两种方式都可以有结果，也都能让调用线程先去做别的事。我要单独想清楚的是，结果怎么回来，以及业务走到哪一步需要这个结果。

| 场景 | 交互怎么走 | 当前步骤可以承诺什么 |
| --- | --- | --- |
| RPC 请求应答 | 调远端方法，返回值或错误关联到原调用。异步客户端可以通过 `Future` 接结果 | 拿到业务响应后，可以做依赖这个结果的决定 |
| MQ Event | 发布一个已发生的事实，各订阅方按自己的职责处理 | 本地事实可以先提交。Broker 受理后，可以确认消息已交接 |
| MQ Command | 请求明确的处理方执行一个动作，需要结果时约定结果消息或查询入口 | 发送方可以先确认任务已登记，再根据后续结果推进业务 |

请求应答也能经过 Broker。可以发一条请求消息，再用回复地址和 `correlationId` 把另一条消息关联回这次请求。如果当前 HTTP 请求始终等最终结果，业务上的等待仍然存在。如果允许先返回「处理中」，上游就可以把业务状态存下来，等结果回来再续着做。排队对耗时任务和下游短时不可用仍有价值，同时系统要负责请求关联、结果状态和超时后的恢复。 [RabbitMQ 的请求应答示例](https://www.rabbitmq.com/tutorials/tutorial-six-java#correlation-id)

## 四、放回项目里的三次通信

### 创建订单时预留库存

Order 在 TCC 的 Try 阶段直接 RPC 调 Inventory 的 `tryReserveOrderInventory`。库存预留结果是订单创建决策的输入。用户点下单后，这条链路要给出创建结果，所以同步取得 Try 结果很自然。假如改成 MQ，接口可以先受理请求并返回「处理中」，然后由订单状态承接后续的库存结果和创建决策。 [Order 创建流程](/Users/zhemengchen/group-buy-market/group-buy-market-order/group-buy-market-order-app/src/main/java/com/github/chenzm77/order/app/process/OrderCreationTccProcess.java:149)

### 订单进入待发货后把预留转为已售

下单时已经预留了货。普通订单支付成功后，或者拼团订单成团推进后，Order 发 `MarkOrderInventorySold`，Inventory 把这笔订单的预留转成已售。命令 Body 只要 `orderId`，Inventory 用它找到自己保存的预留明细。Order 这一步能先提交订单状态和待发命令，Inventory 稍后执行。 [Order 的库存转已售命令](/Users/zhemengchen/group-buy-market/group-buy-market-order/group-buy-market-order-app/src/main/java/com/github/chenzm77/order/app/service/OrderApplicationService.java:479) · [MarkOrderInventorySold 契约](/Users/zhemengchen/group-buy-market/contracts/mq/schema/inventory/MarkOrderInventorySold-v1.json:4)

### 订单进入待发货后更新销量

Order 发出 `OrderReadyToShip`，表达这笔订单已经进入 `WAIT_SHIP`。Goods 订阅后用 `spuId` 和 `totalQuantity` 更新销量投影。销量短暂滞后在业务上可以接受，Order 也无需等 Goods 更新才能确认自己的状态。 [Order 发布待发货事件](/Users/zhemengchen/group-buy-market/group-buy-market-order/group-buy-market-order-app/src/main/java/com/github/chenzm77/order/app/service/OrderApplicationService.java:452) · [Goods 销量处理](/Users/zhemengchen/group-buy-market/group-buy-market-goods/group-buy-market-goods-app/src/main/java/com/github/chenzm77/goods/app/service/SalesProjectionService.java:28)

这几步也让我更容易理解**可靠性的交接点**。Order 把业务变更和 Outbox 记录放进本地事务，防止状态提交后，进程在发送前退出，丢掉待发消息。派发器负责把记录送到 Broker。Broker 接收确认表达的是消息已按配置受理，下游执行成功还得看消费结果。重复投递时，库存用订单资源分支的状态约束重复操作，销量投影用业务消费记录控制重复加销量。 [Order 本地事务与 Outbox](/Users/zhemengchen/group-buy-market/group-buy-market-order/group-buy-market-order-app/src/main/java/com/github/chenzm77/order/app/process/OrderCreationTxSupport.java:80) · [库存确认状态推进](/Users/zhemengchen/group-buy-market/group-buy-market-inventory/group-buy-market-inventory-app/src/main/java/com/github/chenzm77/inventory/app/service/InventoryReservationTransactions.java:112) · [Goods 销量幂等](/Users/zhemengchen/group-buy-market/group-buy-market-goods/group-buy-market-goods-domain/src/main/java/com/github/chenzm77/goods/domain/sales/service/impl/SalesDomainServiceImpl.java:24)

## 五、MQ 契约怎样把两个服务接起来

### 契约的单位和归属

**一类消息有一份契约，按负责它的服务组织。** 同一个 Topic 上可以有多种消息，所以 `OrderReadyToShip` 有自己的 Schema，`OrderCreationCommitted` 也有自己的 Schema。事件通常由掌握这个事实的服务定义。定向命令通常由提供能力的一方定义入参，发起方按这个约定构造消息。因此 `OrderReadyToShip` 归 Order，`MarkOrderInventorySold` 归 Inventory，实际发布这两条消息的可以都是 Order。 [待发货事件 Schema](/Users/zhemengchen/group-buy-market/contracts/mq/schema/order/OrderReadyToShip-v1.json:4) · [库存转已售命令 Schema](/Users/zhemengchen/group-buy-market/contracts/mq/schema/inventory/MarkOrderInventorySold-v1.json:4)

### 用 OrderReadyToShip 看一次接入

| 项目 | 在这条消息里是什么 | 解决什么问题 |
| --- | --- | --- |
| 语义 | 订单首次进入待发货 | 下游收到后可以据此更新销量等读模型 |
| Topic | `order.event.topic` | 两边往哪里写、从哪里接 |
| Tag | `OrderReadyToShip` | 从同一个 Topic 里识别这类消息 |
| Body | `orderId`、`spuId`、`orderType`、`totalQuantity`、`occurredAt` 等 | 两边对齐字段名、类型、必填项和单位。这里 `totalQuantity` 是该订单明细的总件数，`occurredAt` 用毫秒 |
| 消费者组 | `goods-order-ready-to-ship-v1` | RocketMQ 用这个名字管理 Goods 这项订阅的进度和组内分工 |

Order 在 `app/integration/outbound/event` 定义 `OrderReadyToShipEvent`，发出的 JSON 按 Schema 构造。Goods 在 `app/integration/inbound/event` 维护自己的 `OrderReadyToShipEventMessage`。监听器声明 Topic、Tag 和组名，框架把收到的 JSON 转为 Goods 的本地类型，再走应用服务。项目中 `asyncapi.yaml` 管路由和 Schema 引用，单条 JSON Schema 管 Body。里面的 `x-consumers` 还登记了已知消费者组，供开发阶段对照代码。增加一个订阅者属于接入变化，这条事件的字段和含义可以照旧。 [AsyncAPI 路由](/Users/zhemengchen/group-buy-market/contracts/mq/asyncapi.yaml:209) · [Goods 监听器](/Users/zhemengchen/group-buy-market/group-buy-market-goods/group-buy-market-goods-trigger/src/main/java/com/github/chenzm77/goods/trigger/mq/OrderReadyToShipEventConsumer.java:13)

### 软契约怎样约束双方

用我们前面聊 RPC 时的说法，这是软契约。双方各自写 Java 类型，改了一边的字段，两边仍然能各自编译。**字段名、类型、单位和业务含义依然是双方都得遵守的约定。** Schema 可以供双方直接参考，也可以拿来校验真实发出的 JSON，或者作为生成消息类型的输入。编译与自动检查的约束强度来自接入方式。

项目里的 `check.py` 能校验现行 Schema、内嵌样例、精确 Tag 和已登记的消费者组。Order 的消息测试也覆盖了一些序列化和反序列化用法，测试样例与字段断言在 Java 里单独维护。我觉得接下来最值得补的一层，是让发送方拿实际序列化的 JSON 去过 Schema，接收方拿同一份 Schema 的样例去跑自己真正的反序列化。这样即使继续手写本地类型，字段写岔了也有机会在联调前发现。 [契约检查脚本](/Users/zhemengchen/group-buy-market/contracts/mq/check.py:111) · [Order 消息测试](/Users/zhemengchen/group-buy-market/group-buy-market-order/group-buy-market-order-trigger/src/test/java/com/github/chenzm77/order/trigger/mq/MqContractRoundTripTest.java:44)

### 消息版本什么时候演进

服务发布号、RPC API 版本和每条 MQ 消息的版本都可以各自演进。Order 更新内部实现，只要 `OrderReadyToShip` 的结构和语义保持一致，Goods 就继续按 `v1` 消费。**项目首次正式发布前，每类消息都在 `v1` 上迭代，开发历史交给 Git。** [项目 MQ 契约规范](/Users/zhemengchen/group-buy-market/contracts/mq/README.md:30)

正式发布后，兼容变更要看实际读法。比如加一个可选的 `warehouseId`，旧 Goods 能忽略新增字段，新 Goods 也允许它缺席，两边就可以分开发版。如果 `totalQuantity` 改成只统计仓库已经备货的件数，即使字段类型仍然是整数，原有消费者也得适配新的含义。破坏性变更需要让新旧消息可区分，并明确怎么切换和消化仍在途的旧消息。**服务发布以后，旧实例可能还在处理，新实例也可能读到之前留下的旧消息。** 这是 MQ 契约要把版本演进想清楚的地方。 [Schema 兼容性与演进](https://docs.confluent.io/platform/current/schema-registry/fundamentals/schema-evolution.html)

以后设计一次跨服务通信，我会先问**当前步骤要拿到什么结果，工作在哪里交接，任一侧重启后谁来继续**。等这三件事明确了，再定用 RPC、发事件还是发命令，并给跨出去的数据立一份双方能核对的契约。

同步调用和 RPC 契约的推演，以及 Outbox、重复投递、顺序与幂等的实现细节，可以接着对照这两份笔记。 [微服务通信组织方式全景笔记](</Users/zhemengchen/group-buy-market/微服务通信组织方式全景笔记-从HTTP API到RPC与双入口.md>) · [消息队列实践宝典](/Users/zhemengchen/group-buy-market/消息队列实践宝典.md)
