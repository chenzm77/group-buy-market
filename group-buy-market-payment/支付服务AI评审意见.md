# 支付服务 AI 评审意见

## 总体结论

我认可原审查意见中的主要判断：当前支付服务能跑通一条基本支付链路，但从项目统一架构、部署拓扑、分层职责和 MQ 契约治理角度看，仍然有明显需要调整的地方。

这几个问题的优先级建议如下：

```text
P0：支付宝回调入口不应暴露 Controller，应改为网关协议转换后调用 Dubbo RPC。
P0：支付成功消息契约应作为试点，迁移到 payment-api，消费者统一依赖 payment-api。
P1：application service 编排过重，ACL / repository 调用边界需要按项目统一规则收口。
P1：配置类位置需要按你的项目规范调整到 app 层。
P2：支付状态流转、退款链路、消息幂等和事务一致性还需要继续补强。
```

---

## 一、关于支付宝回调 Controller

### 你的意见

支付宝回调目前做成了 `PaymentNotifyController`，你认为不合理。因为实际部署时只有业务网关通过 frp 暴露到公网，支付服务本身不会公网透出。支付宝回调应该先打到公网 nginx，再经 frpc 进入业务网关，由业务网关按 URL 做协议转换，最终调用支付服务 RPC。

### 我的看法

这个判断是对的。

当前实现：

```text
group-buy-market-payment-trigger
└── http
    └── PaymentNotifyController
```

这会让支付服务出现一个 HTTP Controller 入口。按照你的部署模型和项目约束，支付服务不应该直接承担公网 HTTP 回调能力。

更合理的链路应该是：

```text
支付宝公网回调
-> 云服务器 nginx
-> frpc / frps 内网穿透
-> 本机业务网关
-> 网关按 /payment/notify/alipay 做协议转换
-> Dubbo 调用 payment-api 的 RPC 方法
-> payment-trigger/rpc/PaymentServiceRpc
-> payment-app
-> payment-domain
```

### 建议修改

1. 删除或废弃 `PaymentNotifyController`。
2. 在 `payment-api` 的 `IPaymentService` 增加支付宝回调 RPC 方法。
3. 在 `PaymentServiceRpc` 中实现该方法。
4. 网关侧负责 HTTP 参数解析和协议转换。
5. 支付服务只接收一个明确的 RPC DTO，不直接依赖 `HttpServletRequest`。

建议新增 DTO：

```text
payment-api/dto/AlipayNotifyCommandDTO.java
```

字段可以先简单设计为：

```text
Map<String, String> params
```

如果你希望 DTO 更规整，也可以把支付宝关键字段显式展开，同时保留原始参数 map。

建议 RPC 方法：

```text
String handleAlipayNotify(AlipayNotifyCommandDTO request);
```

注意：支付宝要求返回字符串 `success` / `failure`，这个返回语义应该由网关最终透传给支付宝。支付 RPC 可以返回同样的字符串，网关不需要理解太多支付业务。

---

## 二、关于 application service 调用防腐层

### 你的意见

你认为 `PaymentApplicationService` 里直接调用 `OrderProvider`、`PayChannelProvider` 太乱，防腐层和 repository 调用应统一交给 domain service。application service 最多做事件或 command 发送，不应该把编排写得过重。

### 我的看法

从当前项目统一风格角度，我认可这个方向。

当前 `PaymentApplicationService` 同时做了这些事：

```text
1. 调用 OrderProvider 查询订单。
2. 校验订单用户和状态。
3. 判断支付单是否存在。
4. 创建 PaymentOrder。
5. 调用 PayChannelProvider 发起支付宝支付。
6. 更新支付单为 PAYING。
7. 校验支付宝回调签名。
8. 校验金额。
9. 标记支付成功。
10. 发布 PaymentSuccessEvent。
11. 调用支付宝退款。
12. 标记退款中、退款成功。
13. DTO 转换。
```

这导致 application service 变成了“上帝服务”，业务流程、外部调用、状态转换、事件发布都堆在一个类里。

如果按你之前确定的项目风格：

```text
repository 和 acl 调用由 domain service 管
application service 只负责用例入口、事务、DTO 转换、必要的消息发布
```

那支付服务确实需要调整。

### 建议修改

建议把支付领域服务能力重新整理成更粗粒度的用例方法，例如：

```text
PaymentDomainService.createPayment(orderId, channel, userId)
PaymentDomainService.handleChannelNotify(params)
PaymentDomainService.refundPayment(orderId, refundNo, refundReason)
PaymentDomainService.queryPayment(...)
```

其中 domain service 内部调用：

```text
PaymentOrderRepository
OrderProvider
PayChannelProvider
```

application service 调整为：

```text
1. 接收 RPC DTO。
2. 调用 domain service 完成业务用例。
3. 做 DTO 转换。
4. 对支付成功这种跨服务消息，在业务成功后发布 PaymentSuccessEvent。
```

不过这里需要注意一个边界：如果你坚持 domain service 调 ACL，那么 `OrderProvider` 和 `PayChannelProvider` 接口放在 `domain.acl` 是合理的，infrastructure 提供实现也合理。但是 application 不应再直接注入这些 ACL。

建议最终依赖关系：

```text
payment-app -> payment-domain
payment-domain 定义 Repository / ACL 接口
payment-infrastructure 实现 Repository / ACL / MQ Publisher
payment-trigger -> payment-app
```

---

## 三、关于 config 位置

### 你的意见

当前 `PaymentConfig` 和 `AlipaySandboxProperties` 放在 infrastructure 层，你希望配置类放到 app 层，和 `Application`、`ApplicationService` 同级别。

### 我的看法

如果这是你整个项目的统一约定，那支付服务应该服从统一约定。

当前位置：

```text
payment-infrastructure/config/PaymentConfig.java
payment-infrastructure/config/AlipaySandboxProperties.java
```

如果要迁移，建议目标位置：

```text
payment-app/src/main/java/com/github/chenzm77/payment/app/config/PaymentConfig.java
payment-app/src/main/java/com/github/chenzm77/payment/app/config/AlipaySandboxProperties.java
```

但是迁移时要注意 Maven 依赖。

`PaymentConfig` 里创建了 `AlipayClient`，需要依赖支付宝 SDK。当前支付宝 SDK 是由父 pom dependencyManagement 管版本，具体依赖大概率在 infrastructure 模块。如果把配置类迁到 app 模块，需要 app 模块增加：

```text
com.alipay.sdk:alipay-sdk-java
```

同时 `AlipaySandboxProviderImpl` 仍在 infrastructure，需要 import 新包路径下的 `AlipaySandboxProperties`。

也就是说，迁移 config 后的依赖方向会变成：

```text
payment-infrastructure -> payment-app
```

如果当前项目本来就是 app 作为启动模块，并且 infrastructure 被 app 聚合扫描，这个可以接受；但要避免形成循环依赖。

建议改造前先确认当前模块依赖：

```text
payment-app 是否依赖 payment-infrastructure
payment-infrastructure 是否依赖 payment-app
trigger 是否依赖 app
```

如果迁移 config 会制造循环依赖，就要同步调整模块依赖结构。

从你给出的要求看，我建议按你的规范迁移，但必须把 pom 依赖一起处理。

---

## 四、关于支付成功消息契约统一试点

### 你的意见

支付服务可以作为消息类型统一试点。支付服务只有一个生产者：支付成功消息。该消息给订单服务、库存服务消费，订单服务再判断是否拼团订单并通知拼团服务。

### 我的看法

这个试点非常适合。

支付服务当前的问题是：

```text
PaymentSuccessEvent 定义在 payment-domain/domain.event
RocketMqDomainEventPublisher 发送 domain.event.PaymentSuccessEvent
消费者后续如果自己定义消息类，就会再次产生契约不统一问题
```

按照我们后面简化后的 MQ 契约规则，应该改为：

```text
生产者：payment 服务
契约位置：payment-api/api.event/PaymentSuccessEvent.java
消费者：order、inventory 等服务依赖 payment-api
命名：PaymentSuccessEvent
```

### 建议修改

1. 新建：

```text
payment-api/src/main/java/com/github/chenzm77/payment/api/event/PaymentSuccessEvent.java
```

2. 将当前 `domain.event.PaymentSuccessEvent` 迁移到 `api.event`。
3. `PaymentApplicationService` 或消息发布器 import 改为：

```text
com.github.chenzm77.payment.api.event.PaymentSuccessEvent
```

4. `RocketMqDomainEventPublisher` 不应再叫 `DomainEventPublisher`。

当前命名：

```text
DomainEventPublisher
RocketMqDomainEventPublisher
```

但它实际发布的是跨服务 MQ 事件，不是纯领域事件。建议改为：

```text
IntegrationEventPublisher
RocketMqIntegrationEventPublisher
```

如果暂时不想大改接口名，至少先把 `PaymentSuccessEvent` 迁移到 api 层，后续再统一 publisher 命名。

5. 订单服务、库存服务消费支付成功消息时，统一依赖 `payment-api`，不要在订单或库存服务里再定义支付成功消息类型。

建议消息流：

```text
payment-api/api.event/PaymentSuccessEvent
-> payment-app 发布
-> payment-infrastructure 发送 RocketMQ
-> order-trigger 消费 PaymentSuccessEvent
-> order-app 标记订单已支付
-> order-app 根据订单类型判断是否通知 groupbuy
-> inventory-trigger 或 inventory-app 消费 PaymentSuccessEvent，按业务确认库存
```

---

## 五、额外发现的问题

### 1. `markPaying` 和 `markRefunded` 参数命名明显有误

当前接口：

```text
markPaying(Long paymentId, ...)
markRefunded(Long paymentId, ...)
```

但实现里实际调用的是：

```text
paymentOrderRepository.findByOrderId(paymentId)
```

application 调用时也传的是：

```text
saved.getOrderId()
paymentOrder.getOrderId()
```

所以这里参数名不应该叫 `paymentId`，应该叫 `orderId`。

建议改为：

```text
markPaying(Long orderId, String payForm, String payUrl, String rawResponse)
markRefunded(Long orderId, String rawResponse)
```

这是可读性问题，也容易让后续维护者误用。

### 2. `handleAlipayNotify` 存在空指针风险

当前逻辑：

```text
PaymentOrder paymentOrder = paymentDomainService.getByPaymentNo(verifyResult.getPaymentNo());
if (!toYuan(paymentOrder.getAmount()).equals(verifyResult.getTotalAmountYuan())) { ... }
```

`getByPaymentNo` 当前找不到会抛异常，这还算可控。但如果 `verifyResult.getPaymentNo()` 为空，异常语义可能不够清晰。

建议在验签成功后补充基础参数校验：

```text
out_trade_no 不为空
trade_no 不为空
trade_status 不为空
total_amount 不为空
```

### 3. 支付成功事件发布与本地事务一致性需要关注

当前逻辑是在事务方法里直接发布 MQ：

```text
@Transactional
handleAlipayNotify
-> mark success
-> publish PaymentSuccessEvent
```

如果数据库事务提交失败但 MQ 已发送，会出现不一致。

如果 MQ 发送失败但数据库已提交，也会出现不一致。

短期可以先接受，但建议至少在评审结论中标为后续优化项。更稳的方案是：

```text
本地事务内写 payment_order 状态 + outbox_event
事务提交后由 outbox publisher 异步发送 MQ
消费者幂等处理
```

当前阶段可以不做 outbox，但要知道这是隐患。

### 4. 支付成功回调幂等仍需明确

`handlePaySuccess` 使用 CAS 从 `PAYING` 改 `SUCCESS`，这个方向是对的。

但事件发布逻辑是：

```text
PaymentOrder latest = handlePaySuccess(...)
if (latest.isSuccess()) publish(...)
```

如果重复回调时 `latest` 已经是 `SUCCESS`，仍可能再次发布支付成功事件。

建议 domain service 返回一个业务结果，明确本次调用是否真的发生状态变更，例如：

```text
PaySuccessResult
- PaymentOrder paymentOrder
- boolean statusChanged
```

然后 application 只在 `statusChanged == true` 时发布 `PaymentSuccessEvent`。

否则重复回调会导致重复 MQ。虽然消费者也应该幂等，但生产端也应尽量避免重复发送。

### 5. 退款链路还缺少对外消息

当前退款成功只是更新支付单状态，没有看到发布退款成功事件。

如果订单服务需要感知退款中 / 已退款状态，后续应补充：

```text
PaymentRefundingEvent
PaymentRefundedEvent
```

或者由退单服务统一发布退款流程事件。这个要等你梳理退单服务后再定，当前不建议支付服务先自行扩散。

---

## 六、建议落地顺序

### 第一阶段：先修入口和消息契约试点

```text
1. 删除 PaymentNotifyController。
2. 在 IPaymentService 增加 handleAlipayNotify RPC 方法。
3. 新增 AlipayNotifyCommandDTO。
4. PaymentServiceRpc 实现支付宝回调 RPC。
5. PaymentSuccessEvent 从 domain.event 迁移到 payment-api/api.event。
6. 支付成功 MQ producer 使用 payment-api/api.event.PaymentSuccessEvent。
7. 后续 order / inventory consumer 统一依赖 payment-api。
```

这部分最符合你当前审查意见，也最适合作为支付服务试点。

### 第二阶段：收 application service 编排

```text
1. OrderProvider 从 PaymentApplicationService 下沉到 PaymentDomainServiceImpl。
2. PayChannelProvider 从 PaymentApplicationService 下沉到 PaymentDomainServiceImpl。
3. PaymentApplicationService 只保留 DTO 转换、事务入口、发布跨服务事件。
4. domain service 暴露更粗粒度业务方法，减少 application 细节编排。
```

### 第三阶段：调整 config 位置

```text
1. 将 PaymentConfig 迁移到 payment-app/config。
2. 将 AlipaySandboxProperties 迁移到 payment-app/config。
3. 调整 infrastructure 中 AlipaySandboxProviderImpl 的 import。
4. 检查 app / infrastructure Maven 依赖是否出现循环。
```

### 第四阶段：补幂等和一致性

```text
1. 支付成功状态变更结果返回 statusChanged。
2. 只在本次状态真正变更成功时发送 PaymentSuccessEvent。
3. 后续考虑 outbox 事件表。
4. 消费端按 paymentNo 或 eventId 做幂等。
```

---

## 七、最终建议

原审查意见方向是正确的，尤其是这三点：

```text
1. 支付服务不要暴露 Controller，支付宝回调由网关转 RPC。
2. 支付服务可以作为 MQ 消息契约统一试点。
3. application service 当前确实过重，需要把 ACL / repository 相关编排收回 domain service。
```

我建议不要在支付服务里一次性把所有架构问题都改完。优先做最能影响后续服务联调的两件事：

```text
第一，回调入口 RPC 化。
第二，PaymentSuccessEvent 迁移到 payment-api/api.event，作为 MQ 契约统一试点。
```

这两个改完后，订单、库存、拼团后续围绕支付成功事件联动时，就不会再继续扩大消息契约混乱。
