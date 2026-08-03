# 项目架构评估：DDD 与微服务服务划分

## 1. 本文目的

本文结合当前 `group-buy-market` 项目，对以下问题做一次综合评估：

```text
1. 微服务到底解决什么问题。
2. DDD 到底解决什么问题。
3. DDD 单体项目应该怎么组织。
4. DDD + 微服务项目应该怎么拆服务。
5. 当前项目的服务划分是否合理。
6. 后续应该如何调整服务边界。
```

---

## 2. 微服务的核心价值

微服务的核心价值不是性能更好，也不是代码一定更简单。

微服务主要解决的是：

```text
组织协作
独立部署
独立发版
独立扩容
故障隔离
技术栈/团队自治
```

对于 Java 项目来说，微服务最直接的表现就是：

```text
每个服务独立打 jar 包
每个服务独立启动
每个服务独立部署
每个服务有自己的数据库和基础设施依赖
```

### 2.1 独立发版

单体系统里，不同团队改不同模块，最终都要合到一个大应用里发版。

这会导致：

```text
多个团队发版排队
全量回归测试成本高
一个模块出问题影响整个系统上线
不同模块无法按自己的节奏迭代
```

微服务把系统切成多个可独立部署单元后，团队可以只对自己负责的服务做测试和发版。

所以微服务的核心收益是：

```text
从串行全量发版
变成并行独立发版
```

### 2.2 独立扩容

不同业务模块压力不同。

例如：

```text
商品详情访问量高
订单创建访问量中等
支付回调访问量低但重要
库存服务写压力高
拼团查询读压力高
```

微服务可以针对热点服务单独扩容，而不是把整个系统一起扩容。

### 2.3 故障隔离

一个服务一个库，一个服务一套资源，能降低故障扩散范围。

如果所有服务共用一个库，那么数据库集群出问题时，所有服务都会被拖垮。

拆库之后，某个服务的数据库异常不会直接导致所有服务不可用。

---

## 3. 微服务的代价

微服务不是免费午餐。

它带来的代价包括：

```text
本地调用变 RPC 调用，性能下降
调用链路变长，p50 / p99 延迟升高
分布式事务复杂度上升
跨服务联调成本上升
部署运维成本上升
链路追踪、限流、熔断、注册中心等基础设施复杂度上升
数据一致性从强一致变成最终一致
```

所以网上很多“从微服务改回单体后性能提升、成本下降”的案例并不奇怪。

因为微服务本来就会牺牲一部分性能和简单性，换取组织协作、独立发版、独立扩容和故障隔离。

如果项目规模不大、团队不大、发版频率不高，就没有必要上微服务。

当前项目使用微服务的核心原因是：

```text
学习真实互联网后端架构和服务治理能力。
```

这个目标是合理的。

---

## 4. DDD 的核心价值

DDD 和微服务不是同一个目的。

DDD 主要解决的是：

```text
业务复杂度管理
代码可读性
领域模型表达
系统结构与业务结构对齐
防止三层架构腐化
```

传统三层架构容易变成：

```text
Controller
Service 巨大事务脚本
Mapper
数据库表驱动设计
```

时间久了以后，代码结构和业务语言脱节。

DDD 通过：

```text
领域模型
聚合
实体
值对象
领域服务
应用服务
仓储接口
防腐层
限界上下文
```

让系统结构尽量贴合业务结构。

DDD 的重点不是“多写几层包”，而是：

```text
让代码能表达业务概念和业务规则。
```

---

## 5. DDD 单体项目应该怎么组织

如果当前项目不是微服务，而是一个 DDD 单体项目，可以按限界上下文组织模块。

大概形态：

```text
group-buy-market-monolith/
├── user-context
├── auth-context
├── goods-context
├── groupbuy-context
├── order-context
├── inventory-context
├── payment-context
├── refund-context
├── fulfillment-context
├── shared-kernel
└── bootstrap
```

每个 context 内部仍然可以保持：

```text
api
app
domain
infrastructure
trigger
```

或者简化为：

```text
user/
  ├── application
  ├── domain
  ├── infrastructure
  └── adapter
```

### 5.1 DDD 单体的调用方式

在 DDD 单体中，不需要 Dubbo RPC。

上下文之间可以通过：

```text
应用服务接口
领域事件
模块内防腐层
```

例如：

```text
order application
  → goods application facade
  → inventory application facade
```

但仍然要避免直接跨上下文操作对方数据库。

### 5.2 DDD 单体的数据库

DDD 单体可以有一个物理数据库，但逻辑上仍然建议按上下文划分表归属。

例如：

```text
user_* 属于 user context
goods_* 属于 goods context
group_buy_* 属于 groupbuy context
order_* 属于 order context
```

即使物理上在同一个库，也不能随便跨上下文 join 和修改。

### 5.3 DDD 单体的好处

DDD 单体适合：

```text
团队小
项目早期
业务还在快速探索
不想承担微服务基础设施成本
```

它可以保留 DDD 的业务建模收益，同时避免微服务的 RPC、分布式事务、注册中心、链路追踪等复杂度。

---

## 6. DDD + 微服务怎么拆

DDD 中的限界上下文可以指导微服务拆分，但不能机械等同。

比较准确的关系是：

```text
限界上下文是业务语义边界。
微服务是部署和团队自治边界。
```

两者经常一致，但不是必须一一对应。

### 6.1 一个限界上下文可以对应一个微服务

这是最常见情况。

例如当前项目：

```text
商品上下文 → goods-service
拼团上下文 → groupbuy-service
订单上下文 → order-service
支付上下文 → payment-service
库存上下文 → inventory-service
用户上下文 → user-service
认证上下文 → auth-service
```

### 6.2 多个限界上下文可以先放在一个服务

如果两个上下文：

```text
团队相同
发版节奏一致
数据强相关
业务复杂度不高
```

可以先放在一个服务里。

例如早期项目可以把：

```text
payment + refund
```

合成一个支付结算服务。

也可以把：

```text
auth + user
```

合成一个用户认证服务。

### 6.3 一个大限界上下文也可以拆成多个服务

如果上下文非常大，也可以按子域或能力拆多个服务。

例如大型商品域可能拆成：

```text
商品基础服务
商品搜索服务
商品价格服务
商品库存服务
商品推荐服务
```

但这是业务规模变大之后才需要。

---

## 7. 微服务拆分要综合考虑哪些因素

DDD 的限界上下文只是一个重要输入。

真正拆微服务时，还要考虑：

```text
1. 业务语义边界
2. 团队归属
3. 发版频率
4. 数据所有权
5. 扩容需求
6. 故障隔离需求
7. 调用频率
8. 一致性要求
9. 未来演进方向
```

### 7.1 业务语义边界

不同业务语言、不同核心模型，适合拆开。

例如：

```text
商品：SPU / SKU / SpecKey / SpecValue
拼团：Team / TeamMember / ActivityStats
订单：Order / OrderItem / OrderStatus
支付：PaymentOrder / PaymentChannel
库存：Inventory / StockOccupy
```

这些领域语言明显不同，拆开合理。

### 7.2 数据所有权

一个服务应该拥有自己的数据。

例如：

```text
goods-service 拥有商品库表
groupbuy-service 拥有拼团 team/member/stats 表
order-service 拥有订单表
payment-service 拥有支付单表
inventory-service 拥有库存表
```

其他服务不能直接查库，只能通过 RPC/MQ 获取信息。

### 7.3 发版频率

发版频率差异越大，越适合拆。

例如：

```text
商品规格模型可能频繁改
支付接入可能低频但风险高
拼团玩法可能频繁迭代
履约逻辑可能相对稳定
```

拆成服务后，可以按各自节奏发版。

### 7.4 调用频率和性能

如果两个模块之间调用极其频繁，且强一致要求高，就要谨慎拆。

因为本地调用变 RPC 会增加延迟和失败概率。

例如商品详情短期由 goods-service 聚合 groupbuy-service 数据可以接受，但长期更适合 Gateway/BFF 聚合，避免商品服务和拼团服务耦合过深。

### 7.5 一致性要求

强一致要求高的东西不宜过度拆。

如果必须拆，就要接受：

```text
最终一致性
事务消息
补偿任务
幂等消费
状态机兜底
```

例如：

```text
订单创建
库存确认
支付成功
拼团成团
退款
```

都不能靠一个本地事务解决，必须设计最终一致性链路。

---

## 8. 当前项目服务划分评估

当前项目大致服务：

```text
group-buy-market-user
group-buy-market-auth
group-buy-market-goods
group-buy-market-groupbuy
group-buy-market-order
group-buy-market-inventory
group-buy-market-payment
group-buy-market-refund
group-buy-market-fulfillment
```

整体拆分是合理的，尤其适合作为微服务学习项目。

---

## 9. User 与 Auth 是否应该拆开

### 当前拆分

```text
user-service：用户资料、地址、用户基础信息
auth-service：验证码、登录、session、refreshToken、登出
```

### 评价

这个拆分在真实大系统里可以成立。

原因：

```text
认证登录和用户资料是不同能力
认证服务关注安全、token、session、验证码
用户服务关注用户档案、地址、状态
```

但如果是小项目，也可以合并。

### 当前项目建议

继续拆开。

理由：

```text
1. 你要学习 auth 和 user 的边界。
2. auth-service 和 gateway 协作很有架构价值。
3. user-service 可以作为其他服务查询用户基础资料的通用服务。
```

---

## 10. Goods 与 GroupBuy 是否应该拆开

### 当前拆分

```text
goods-service：SPU / SKU / 规格 / 商品活动基础配置 / 商品搜索
groupbuy-service：拼团 team / member / activity_stats / zset / 拼团状态机
```

### 评价

拆开合理。

原因：

```text
商品是静态商品域
拼团是交易玩法域
两者变化频率不同
拼团有状态机和事件驱动
商品有规格和搜索索引
```

### 需要注意

商品详情页是视图聚合，不代表 goods-service 就应该永久依赖 groupbuy-service。

当前阶段 goods-service 临时调用 groupbuy-service 可以接受。

长期更合理：

```text
Gateway/BFF 聚合 goods + groupbuy
```

---

## 11. Order 与 Inventory 是否应该拆开

拆开合理。

原因：

```text
订单关注交易单据和状态机
库存关注可售库存、占用、扣减、释放
库存通常需要独立扩容和高并发保护
```

代价是订单创建不能再靠本地事务完成库存扣减。

需要：

```text
库存确认 RPC / MQ
库存占用记录
库存释放事件
幂等和补偿
```

作为微服务学习项目，这个拆分有价值。

---

## 12. Payment 与 Refund 是否应该拆开

这个可以讨论。

### 拆开优点

```text
支付和退款状态机不同
退款可能有独立审核、补偿和重试
退款链路可以独立发版
```

### 拆开缺点

```text
支付与退款高度相关
早期拆开会增加通信复杂度
```

### 当前项目建议

作为学习项目，拆开可以接受。

但要意识到：

```text
payment/refund 拆开更多是为了学习复杂交易链路
生产早期未必一定这样拆
```

---

## 13. Fulfillment 是否应该独立

履约服务独立合理。

原因：

```text
订单支付成功后才进入履约
履约状态与订单状态相关但不相同
发货、收货、物流轨迹属于独立业务能力
```

履约也常常和仓储、物流、售后相关，后续独立演进价值高。

---

## 14. 当前项目如果是 DDD 单体，应该是什么样

如果不做微服务，建议单体结构是：

```text
group-buy-market-monolith/
├── bootstrap
├── shared-kernel
├── user
│   ├── application
│   ├── domain
│   ├── infrastructure
│   └── adapter
├── auth
├── goods
├── groupbuy
├── order
├── inventory
├── payment
├── refund
└── fulfillment
```

每个业务模块就是一个限界上下文。

模块之间不要直接访问对方数据库表，而是通过：

```text
application facade
domain event
ACL adapter
```

通信方式从 Dubbo 变成本地接口调用。

数据库可以物理共库，但逻辑上仍然按上下文拥有表。

---

## 15. 当前项目 DDD + 微服务是否合理

整体合理。

当前服务基本对应业务限界上下文：

```text
Auth Context → auth-service
User Context → user-service
Goods Context → goods-service
GroupBuy Context → groupbuy-service
Order Context → order-service
Inventory Context → inventory-service
Payment Context → payment-service
Refund Context → refund-service
Fulfillment Context → fulfillment-service
```

这对于学习微服务和 DDD 是合适的。

不足是：

```text
服务数量对个人项目来说偏多
跨服务契约还没有完全收口
RPC/MQ 边界还在调整中
Gateway 尚未实现
统一监控、链路追踪、限流熔断还没补齐
```

但这些是阶段性问题，不代表拆分方向错。

---

## 16. 后续架构演进建议

### 16.1 当前迭代目标

先完成各服务内部 v2.0：

```text
user/auth/goods/groupbuy 内部模型稳定
服务内 DDD 分层稳定
主要业务能力可运行
```

不要强行一次性统一所有服务间通信。

### 16.2 下一轮：通信契约收口

专门整理：

```text
RPC 接口
Command DTO
Response DTO
ACL VO
MQ Event
MQ Command
Topic / Tag
Consumer
幂等字段
```

统一规则：

```text
查询类走 RPC
必须立即知道结果的操作走 RPC
状态通知走 MQ
超时任务走延迟 MQ
读模型投影走领域事件
```

### 16.3 再下一轮：Gateway

实现：

```text
HTTP 入口
Cookie 读写
session 校验
RpcContext 透传
异常映射
响应裁剪
Dubbo 调用适配
```

### 16.4 再后续：可观测性和治理

补：

```text
traceId
日志链路
MQ 消费日志
RPC 调用日志
限流熔断
超时控制
重试策略
死信补偿
```

---

## 17. 最终评价

当前项目使用 DDD + 微服务是合理的。

但要明确：

```text
DDD 是业务复杂度管理方法。
微服务是部署、团队协作和扩容治理方法。
限界上下文可以指导微服务拆分，但不能机械等同于微服务。
```

当前服务拆分总体符合业务边界，也适合学习：

```text
用户认证
商品规格
拼团状态机
订单交易
库存占用
支付退款
履约售后
```

这些上下文的业务语言和数据所有权都比较清楚。

所以这个项目的架构方向是成立的。

后续重点不是推翻拆分，而是继续收口：

```text
服务内模型稳定
服务间契约稳定
RPC/MQ 边界稳定
Gateway 完成 HTTP 到 RPC 的适配
最终一致性链路完善
```

完成这些后，这个项目会从“微服务学习项目”逐步接近一个完整的互联网交易系统架构样板。
