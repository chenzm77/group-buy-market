# DDD 限界上下文概念澄清与项目映射

## 1. 先给结论

限界上下文不是一个必然存在的物理目录，也不是必须对应一个微服务。

限界上下文的本质是：

```text
一个概念模型能够保持一致解释的边界。
```

更直接地说：

```text
同一个词，在这个边界里面只能有一种业务含义。
同一个对象，在这个边界里面只服务于一套业务规则。
这个边界外面，哪怕名字一样，也可以有完全不同的含义和模型。
```

所以限界上下文不是在问：

```text
这个目录在哪里？
这个服务在哪里？
这个表在哪里？
```

而是在问：

```text
这套业务语言在哪里保持一致？
这个模型在哪里成立？
这个词在哪个范围内不会产生歧义？
```

---

## 2. 为什么你会觉得限界上下文抽象

因为实体、聚合根、Repository、ApplicationService 都有很明确的代码形态。

例如：

```text
实体：Java class
聚合根：Java class
Repository：interface
ApplicationService：service class
DomainService：service class
```

但限界上下文不是一个固定代码元素。

它更像：

```text
模型解释范围
业务语言边界
团队沟通边界
数据所有权边界
```

所以它在单体里不一定有强物理实体。

在单体里，它可能只是：

```text
一个包
一个模块
一个 Maven module
一个业务目录
一个命名空间
一个架构约束
```

在微服务里，它经常被实现成：

```text
一个服务
一个数据库
一组 API
一套领域模型
```

但注意：

```text
微服务只是限界上下文的一种物理实现方式，不是限界上下文本身。
```

---

## 3. 限界上下文存在的意义

限界上下文的意义是解决一个问题：

```text
同一个词，在不同业务场景里含义不同，不能强行用一个统一模型表达所有场景。
```

DDD 反对的是：

```text
试图设计一个全系统通用的大模型。
```

因为大模型最后会变成混乱模型。

例如电商系统里的“商品”。

在商品服务里：

```text
商品 = SPU / SKU / 规格 / 图片 / 价格 / 上下架状态
```

在订单服务里：

```text
商品 = 订单项快照，包括 spuName、skuSpecJson、skuImage、成交价
```

在库存服务里：

```text
商品 = skuId 对应的一份可售库存
```

在搜索服务里：

```text
商品 = 可被检索和排序的索引文档
```

这些都可以叫“商品”，但它们不是同一个模型。

限界上下文就是允许你说：

```text
在 goods context 里，商品是商品聚合。
在 order context 里，商品是订单商品快照。
在 inventory context 里，商品只是 skuId 维度的库存对象。
```

这就是它的价值。

---

## 4. 通用语言不是全公司统一语言

你说：

```text
限界上下文里应该拥有通用语言，内部对每个单位语义理解一致。
```

这个理解是对的。

但关键是：

```text
通用语言不是全项目统一语言，而是上下文内统一语言。
```

同一个词在不同上下文可以不同。

例如“订单”：

### 在 order context

```text
订单 = 交易单据
关注创建、支付、取消、关闭、完成
```

### 在 payment context

```text
订单 = 支付单关联的业务单号
关注支付金额、支付渠道、支付状态
```

### 在 fulfillment context

```text
订单 = 待履约任务来源
关注发货、物流、签收
```

如果强行设计一个全局 `Order` 模型，里面同时包含：

```text
订单状态
支付渠道
退款单号
物流单号
库存占用记录
拼团信息
收货状态
```

这个模型很快就腐化。

限界上下文就是告诉你：

```text
不要让一个模型跨所有场景解释一切。
```

---

## 5. 子域和限界上下文的区别

这两个概念容易混。

### 5.1 子域是什么

子域是从业务问题空间划分出来的业务能力区域。

例如本项目的问题空间是：

```text
拼团电商平台
```

它下面有子域：

```text
用户
认证
商品
拼团
订单
库存
支付
退款
履约
```

子域是在问：

```text
业务上有哪些能力块？
```

### 5.2 限界上下文是什么

限界上下文是从解决方案空间划分出来的模型边界。

它在问：

```text
哪一套模型在哪个边界内成立？
```

### 5.3 二者关系

常见关系是：

```text
一个子域对应一个限界上下文
```

但不是强制。

可能是：

```text
一个子域拆多个上下文
多个子域合一个上下文
```

例如大型商品域可能拆成：

```text
商品资料上下文
商品价格上下文
商品搜索上下文
商品推荐上下文
```

而小项目里可能把：

```text
支付 + 退款
```

放在一个上下文里。

---

## 6. 限界上下文在实践中为什么模糊

因为它本来就是分析工具，不是代码语法。

它没有像 Java class 那样的硬边界。

所以实践中判断上下文边界，通常看这些信号：

```text
1. 同一个词是否在不同场景含义不同。
2. 同一个对象是否承载了不同业务规则。
3. 两块业务是否由不同团队负责。
4. 两块业务是否有不同发版节奏。
5. 两块业务是否有不同数据所有权。
6. 两块业务是否可以独立演进。
7. 如果合成一个模型，是否会变成大而全的贫血对象。
```

如果这些信号明显，就应该划分上下文。

---

## 7. 本项目的限界上下文怎么理解

当前项目可以这样看。

---

## 8. Auth Context

### 8.1 这个上下文的语言

```text
验证码
登录
session
refreshToken
登出
认证凭证
登录态
```

### 8.2 核心模型

```text
AuthSession
RefreshToken
PhoneNumber
UserPrincipal
```

### 8.3 为什么它是独立上下文

因为这里的“用户”不是完整用户资料。

在 auth context 里，用户只是：

```text
可以被认证的主体
```

它关注：

```text
这个手机号能不能登录
验证码对不对
session 是否有效
refreshToken 是否有效
```

不关注：

```text
用户地址
用户昵称如何编辑
用户资料展示
```

所以 auth context 里的 `UserPrincipal` 不是 user context 的 `User`。

这就是限界上下文的意义。

---

## 9. User Context

### 9.1 这个上下文的语言

```text
用户
手机号
昵称
头像
用户状态
地址
默认地址
```

### 9.2 核心模型

```text
User
Address
```

### 9.3 和 Auth 的区别

同样是“用户”，含义不同。

在 user context：

```text
用户 = 个人资料和地址的拥有者
```

在 auth context：

```text
用户 = 可认证主体
```

所以 user-service 给 auth-service 的应该是防腐后的：

```text
UserPrincipal
```

而不是把 user 的完整模型塞给 auth。

---

## 10. Goods Context

### 10.1 这个上下文的语言

```text
SPU
SKU
规格维度
规格值
商品图片
商品详情
商品搜索
活动基础配置
```

### 10.2 核心模型

```text
Spu
Sku
SpecKey
SpecValue
Activity
ActivityItem
SpuIndexDoc
```

### 10.3 这里的“活动”是什么意思

goods context 里的活动不是拼团运行态。

它更像：

```text
商品挂了一个活动配置
活动什么时间开始
活动下哪些 sku 有活动价
```

它不关心：

```text
有多少团正在拼
有多少人已经拼成
哪些 team 可以加入
```

这些属于 groupbuy context。

所以 goods context 里的 `Activity` 和 groupbuy context 里的拼团活动运行态不是一个模型。

---

## 11. GroupBuy Context

### 11.1 这个上下文的语言

```text
开团
参团
团
团成员
成团
拼团失败
超时关团
活动动态统计
可参团 team
```

### 11.2 核心模型

```text
GroupTeam
TeamMember
ActivityStats
TeamRanking
```

### 11.3 和 Goods 的区别

同样说“活动”，在两个上下文含义不同。

在 goods context：

```text
活动 = 商品活动配置
```

在 groupbuy context：

```text
活动 = 拼团运行态的归属维度
```

这就是为什么 goods 调 groupbuy 要走防腐层：

```text
ShopDetailGroupResponseDTO
  → GroupBuyShopDetail
```

而不是直接拿 groupbuy DTO 进 goods domain。

---

## 12. Order Context

### 12.1 这个上下文的语言

```text
订单
订单项
创建订单
取消订单
支付中
已支付
已关闭
已完成
订单快照
```

### 12.2 核心模型

```text
Order
OrderItem
```

### 12.3 这里的商品是什么

在 order context，商品不是 goods 的 `Spu/Sku`。

订单里的商品是：

```text
下单瞬间的商品快照
```

字段可能是：

```text
spuId
spuName
skuId
skuSpecJson
skuImage
dealPrice
```

订单不能依赖商品后续变化。

所以这里又体现了限界上下文：

```text
goods 里的 SKU 是可售卖单元
order 里的 SKU 信息是历史交易快照
```

---

## 13. Inventory Context

### 13.1 这个上下文的语言

```text
库存
可售库存
占用库存
扣减库存
释放库存
库存流水
```

### 13.2 核心模型

```text
Inventory
StockOccupy
StockJournal
```

### 13.3 这里的 SKU 是什么

在 inventory context，SKU 不是商品展示对象。

它只是：

```text
库存维度 ID
```

库存服务不关心：

```text
规格名
商品图片
活动名称
商品描述
```

它只关心：

```text
skuId 有多少库存
占用了多少
能不能扣减
能不能释放
```

---

## 14. Payment Context

### 14.1 这个上下文的语言

```text
支付单
支付渠道
支付流水
支付成功
支付失败
支付回调
```

### 14.2 核心模型

```text
PaymentOrder
PaymentRecord
```

### 14.3 这里的订单是什么

在 payment context，订单只是：

```text
支付单关联的业务单号
```

它不应该承载完整订单模型。

这就是为什么 payment-service 不应该直接依赖 order domain model。

---

## 15. Refund Context

### 15.1 这个上下文的语言

```text
退款单
退款申请
退款中
退款成功
退款失败
退款回调
```

### 15.2 核心模型

```text
RefundOrder
RefundRecord
```

退款和支付强相关，但语义不一样。

支付关注：

```text
钱收进来
```

退款关注：

```text
钱退回去
```

在复杂交易系统里拆开可以成立。

---

## 16. Fulfillment Context

### 16.1 这个上下文的语言

```text
履约
发货
物流
签收
履约单
```

### 16.2 核心模型

```text
FulfillmentOrder
Shipment
```

在 fulfillment context，订单不是交易订单完整模型，而是：

```text
一个需要被履约的任务来源
```

---

## 17. 为什么不是整个项目一个限界上下文

你说：

```text
如果按通用语言一致这个标准，可能整个项目都在一个限界上下文里。
```

这个说法在很小的项目里可能成立。

但当前项目已经有明显语义分裂。

例如：

```text
商品
订单
库存
支付
拼团
用户
活动
```

这些词在不同场景里的含义已经不同。

最典型的是：

```text
商品
活动
订单
用户
SKU
```

它们不可能用一套模型解释所有业务。

所以当前项目不适合看成一个限界上下文。

---

## 18. 判断限界上下文的实用方法

不要从概念定义出发，而从模型冲突出发。

问几个问题：

### 18.1 同一个词是否含义不同

例如：

```text
活动
```

在 goods：

```text
商品活动配置
```

在 groupbuy：

```text
拼团运行态维度
```

含义不同，应该分上下文。

### 18.2 同一个对象是否有不同生命周期

例如 SKU：

```text
goods 中 SKU 有上下架、规格、图片、价格
inventory 中 SKU 只有库存生命周期
order 中 SKU 是订单快照
```

生命周期不同，应该分上下文。

### 18.3 是否会出现大而全模型

如果你设计一个全局 `Sku`，它要包含：

```text
规格
价格
图片
库存
订单成交价
退款状态
搜索字段
```

这说明上下文混了。

### 18.4 是否能独立演进

商品规格模型可以大改，而库存模型不用动。

拼团玩法可以大改，而支付模型不用动。

这说明边界成立。

---

## 19. 限界上下文和代码怎么对应

在你的微服务项目里，一个服务基本就是一个限界上下文的物理实现。

例如：

```text
group-buy-market-goods = Goods Context
group-buy-market-groupbuy = GroupBuy Context
```

但不要理解成：

```text
服务 = 限界上下文的定义
```

更准确是：

```text
我们识别出 Goods Context，然后用 goods-service 实现它。
```

单体里可以是：

```text
com.github.chenzm77.goods
```

微服务里可以是：

```text
group-buy-market-goods.jar
```

限界上下文先于代码结构存在。

代码结构只是它的实现方式。

---

## 20. 防腐层和限界上下文的关系

防腐层存在的原因就是限界上下文不同。

如果两个上下文模型完全一致，就不需要防腐。

例如 goods 调 groupbuy：

```text
groupbuy 返回 ShopDetailGroupResponseDTO
goods 不能直接把它当自己的领域模型
goods 应转换为 GroupBuyShopDetail
```

这说明：

```text
goods 和 groupbuy 是两个上下文。
```

再比如 auth 调 user：

```text
user-service 返回 UserResponseDTO
auth-service 转成 UserPrincipal
```

也说明：

```text
auth 和 user 是两个上下文。
```

防腐层就是上下文边界在代码里的体现。

---

## 21. 限界上下文的代码信号

虽然限界上下文本身不是一个 Java 类，但它会在代码里留下信号：

```text
1. 独立的 domain model。
2. 独立的 repository 接口。
3. 独立的 application service。
4. 独立的数据表所有权。
5. 跨上下文调用需要 ACL。
6. 跨上下文消息需要事件/命令 DTO。
7. 不直接复用对方 domain model。
```

你当前项目已经有这些信号。

例如：

```text
auth 的 UserPrincipal
goods 的 GroupBuyShopDetail
order 的商品快照
inventory 的 skuId 库存模型
```

这些都说明上下文边界是实际存在的。

---

## 22. 当前项目的上下文映射

可以画成：

```text
Auth Context
  → depends on User Context through UserProfileProvider

Goods Context
  → depends on GroupBuy Context through GroupBuyShopDetailProvider

Order Context
  → depends on Goods / Inventory / GroupBuy through ACL or RPC

Payment Context
  → notifies Order Context through MQ

GroupBuy Context
  → receives order/payment/refund related commands through MQ/RPC

Fulfillment Context
  → receives paid order / group success events
```

上下文之间不是不能调用，而是不能共享模型。

---

## 23. 你该如何理解限界上下文

你可以不用把它想得玄学。

把它理解成一句话：

```text
限界上下文 = 某套领域模型和业务语言的适用范围。
```

再实用一点：

```text
如果跨过这个边界，同一个词的含义会变，模型就不能直接复用。
```

这就是限界上下文。

---

## 24. 对当前项目的最终判断

当前项目的限界上下文划分是成立的。

不是因为它们已经是微服务，而是因为它们的模型语义确实不同：

```text
Auth：认证主体和登录态
User：用户资料和地址
Goods：商品、规格、活动基础配置
GroupBuy：拼团 team/member 和活动运行态
Order：交易订单和商品快照
Inventory：SKU 库存
Payment：支付单和支付回调
Refund：退款单和退款回调
Fulfillment：履约任务
```

这些上下文之间可以通信，但不应该共享领域模型。

这就是你项目中 DDD 限界上下文的实际意义。

---

## 25. 最终结论

限界上下文不是一个神秘概念。

它解决的就是：

```text
不要让一个模型解释所有业务。
```

在你的项目里，它最直接的体现是：

```text
同一个词在不同服务里有不同含义。
不同服务有自己的领域模型。
跨服务调用必须经过防腐层。
每个服务拥有自己的数据。
```

所以你可以这样记：

```text
实体、聚合根、Repository 是上下文内部的建模工具。
限界上下文是告诉你这些模型的有效范围在哪里。
```

这就是限界上下文在 DDD 中存在的意义。
