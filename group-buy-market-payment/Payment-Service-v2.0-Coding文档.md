# Payment Service v2.0 Coding 文档

## 一、改造背景

支付服务当前已经具备基础能力：

- 创建支付单；
- 调用支付宝沙箱生成支付页；
- 接收支付宝异步回调；
- 标记支付成功；
- 发起退款；
- 查询支付单。

但当前实现与项目整体架构规范存在偏差，主要问题包括：

1. 支付宝回调入口使用了 `Controller`，不符合部署拓扑。支付服务不应直接暴露公网 HTTP 接口。
2. `PaymentApplicationService` 编排过重，直接调用 `OrderProvider`、`PayChannelProvider`，防腐层和仓储调用边界不统一。
3. `PaymentConfig`、`AlipaySandboxProperties` 当前位于 `infrastructure` 层，不符合项目配置类放在 `app` 层的约定。
4. `PaymentSuccessEvent` 定义在 `domain.event`，但实际用于跨服务 MQ，消息契约位置不正确。
5. 支付成功回调重复通知时，当前实现可能重复发送支付成功消息。
6. 支付成功消息与本地事务存在一致性风险，短期先通过幂等约束控制，长期可演进 outbox。

Payment Service v2.0 的目标是：

- 去掉支付服务 HTTP Controller；
- 将支付宝回调改造成 RPC 能力，由业务网关做 HTTP 到 RPC 的协议转换；
- 收敛 application service 编排；
- 将支付成功消息作为 MQ 契约统一试点；
- 恢复并采用 `Event` / `Command` 语义分野；
- 保证支付成功消息由事实发生方 payment 服务定义在 `payment-api/api.event`；
- 为订单、库存后续消费支付成功事件提供统一契约。

---

## 二、v2.0 总体改造目标

### 1. 入口改造

支付服务不再暴露 HTTP Controller。

原链路：

```text
支付宝 -> PaymentNotifyController -> PaymentApplicationService
```

目标链路：

```text
支付宝公网回调
-> 云服务器 nginx
-> frpc / frps
-> 本机业务网关
-> 网关按 URL 做协议转换
-> Dubbo 调用 IPaymentService.handleAlipayNotify
-> PaymentServiceRpc
-> PaymentApplicationService
-> PaymentDomainService
```

支付服务内部只保留 RPC trigger，不保留 HTTP trigger。

### 2. 分层改造

目标职责：

```text
payment-api
  对外 RPC 契约、RPC DTO、跨服务 MQ Event / Command 契约

payment-trigger
  Dubbo RPC 实现，不包含 Controller

payment-app
  应用服务、事务入口、DTO 转换、跨服务 Event / Command 发布
  配置类放在 app/config

payment-domain
  支付聚合、领域服务、仓储接口、防腐层接口、领域业务规则
  repository 和 acl 调用由 domain service 组织

payment-infrastructure
  repository 实现、acl 实现、支付宝 SDK 适配、RocketMQ 发布实现

payment-types
  通用常量、枚举、异常、基础类型
```

### 3. MQ 契约改造

采用 `Event` / `Command` 分野：

```text
Event：已经发生的业务事实，由事实发生方定义。
Command：要求目标服务执行动作，由命令处理方 / 能力提供方定义。
DTO：RPC / HTTP / 查询入参出参，不作为 MQ 消息默认命名。
```

支付服务 v2.0 本阶段只处理支付成功消息：

```text
PaymentSuccessEvent
```

它表示“支付服务已经确认支付成功”这一业务事实，因此：

```text
定义方：payment 服务
契约位置：payment-api/api.event
消费者：order 服务、inventory 服务，后续如有其他服务也依赖 payment-api
```

---

## 三、目录结构目标

### 1. payment-api

新增：

```text
group-buy-market-payment-api
└── src/main/java/com/github/chenzm77/payment/api
    ├── IPaymentService.java
    ├── dto
    │   ├── CreatePaymentCommandDTO.java
    │   ├── CreatePaymentResponseDTO.java
    │   ├── RefundPaymentCommandDTO.java
    │   ├── RefundPaymentResponseDTO.java
    │   ├── QueryPaymentRequestDTO.java
    │   ├── PaymentDTO.java
    │   └── AlipayNotifyCommandDTO.java
    └── event
        └── PaymentSuccessEvent.java
```

说明：

- `AlipayNotifyCommandDTO` 是 RPC 入参 DTO，不是 MQ Command。
- `PaymentSuccessEvent` 是跨服务 MQ Event，必须定义在 `api.event`。

### 2. payment-trigger

目标结构：

```text
group-buy-market-payment-trigger
└── src/main/java/com/github/chenzm77/payment/trigger
    ├── context
    │   └── RpcUserContext.java
    ├── filter
    │   └── PaymentServiceExceptionFilter.java
    └── rpc
        └── PaymentServiceRpc.java
```

删除或废弃：

```text
payment-trigger/http/PaymentNotifyController.java
```

支付服务 v2.0 不允许存在 Controller。

### 3. payment-app

新增：

```text
group-buy-market-payment-app
└── src/main/java/com/github/chenzm77/payment/app
    ├── Application.java
    ├── config
    │   ├── PaymentConfig.java
    │   └── AlipaySandboxProperties.java
    └── service
        └── PaymentApplicationService.java
```

`PaymentConfig` 和 `AlipaySandboxProperties` 从 `infrastructure.config` 迁移至 `app.config`。

### 4. payment-domain

目标结构：

```text
group-buy-market-payment-domain
└── src/main/java/com/github/chenzm77/payment/domain
    ├── acl
    │   ├── OrderProvider.java
    │   └── PayChannelProvider.java
    ├── payment
    │   ├── model/aggregate/PaymentOrder.java
    │   └── repository/PaymentOrderRepository.java
    └── service
        ├── PaymentDomainService.java
        └── impl/PaymentDomainServiceImpl.java
```

删除或废弃：

```text
payment-domain/event/PaymentSuccessEvent.java
```

`DomainEventPublisher` 如当前只用于跨服务 MQ，建议迁移或重命名为集成事件发布接口。v2.0 可分两种处理方式：

- 推荐：改名为 `IntegrationEventPublisher`；
- 保守：暂时保留接口名，但事件类型必须使用 `payment-api/api.event.PaymentSuccessEvent`。

---

## 四、API 契约改造

### 1. 新增 AlipayNotifyCommandDTO

位置：

```text
group-buy-market-payment-api/src/main/java/com/github/chenzm77/payment/api/dto/AlipayNotifyCommandDTO.java
```

用途：

- 由业务网关将支付宝 HTTP 回调参数转换后，通过 Dubbo 调用支付服务。
- 支付服务不直接依赖 `HttpServletRequest`。

字段建议：

```text
Map<String, String> params
```

如果后续要更强约束，可以扩展显式字段：

```text
outTradeNo
tradeNo
tradeStatus
totalAmount
appId
sellerId
rawParams
```

v2.0 第一阶段建议先用 `Map<String, String> params`，保持对支付宝参数的兼容性。

### 2. 修改 IPaymentService

当前：

```text
CreatePaymentResponseDTO createPayment(CreatePaymentCommandDTO request);
RefundPaymentResponseDTO refundPayment(RefundPaymentCommandDTO request);
PaymentDTO queryPayment(QueryPaymentRequestDTO request);
```

目标：

```text
CreatePaymentResponseDTO createPayment(CreatePaymentCommandDTO request);
RefundPaymentResponseDTO refundPayment(RefundPaymentCommandDTO request);
PaymentDTO queryPayment(QueryPaymentRequestDTO request);
String handleAlipayNotify(AlipayNotifyCommandDTO request);
```

说明：

- 返回 `success` / `failure` 字符串，方便网关直接透传给支付宝。
- 支付宝验签失败、金额不一致等业务异常仍通过 `AppException` 抛出，由 Dubbo filter 或网关统一转换。

---

## 五、支付宝回调 RPC 化

### 1. 删除 Controller

删除：

```text
PaymentNotifyController.java
```

同时检查：

- 是否还有 `@RestController`；
- 是否还有 `@RequestMapping`；
- payment-trigger 是否还依赖 web starter；
- payment 服务是否还暴露 HTTP 回调入口。

### 2. PaymentServiceRpc 新增方法

在 `PaymentServiceRpc` 中实现：

```text
handleAlipayNotify(AlipayNotifyCommandDTO request)
```

逻辑：

```text
1. 校验 request 不为空。
2. 校验 params 不为空。
3. 调用 PaymentApplicationService.handleAlipayNotify(request)。
4. 返回 success / failure。
```

### 3. PaymentApplicationService 调整

当前：

```text
handleAlipayNotify(Map<String, String> params)
```

目标：

```text
handleAlipayNotify(AlipayNotifyCommandDTO request)
```

或保留内部私有方法：

```text
handleAlipayNotify(Map<String, String> params)
```

但对 RPC 暴露的 application 方法建议使用 DTO。

---

## 六、Application / Domain 编排收敛

### 1. 当前问题

`PaymentApplicationService` 当前直接依赖：

```text
PaymentDomainService
OrderProvider
PayChannelProvider
DomainEventPublisher
```

其中 `OrderProvider`、`PayChannelProvider` 属于防腐层接口，应统一交由 `PaymentDomainServiceImpl` 编排。

当前 application service 过重，包含：

```text
订单校验
支付单创建
支付渠道调用
支付中状态更新
支付宝回调验签
金额校验
支付成功状态流转
退款渠道调用
退款状态流转
MQ 事件发布
DTO 转换
```

### 2. 目标职责

`PaymentApplicationService` 保留：

```text
1. 接收 RPC DTO。
2. 开启事务。
3. 调用 PaymentDomainService 完成业务用例。
4. DTO 转换。
5. 在支付成功状态发生真实变更后发布 PaymentSuccessEvent。
```

`PaymentDomainServiceImpl` 负责：

```text
1. 查询订单信息。
2. 校验订单归属用户。
3. 校验订单状态是否可支付。
4. 创建支付单。
5. 调用支付宝 pagePay。
6. 标记支付单 PAYING。
7. 验证支付宝回调。
8. 校验金额。
9. CAS 标记支付成功。
10. 调用支付宝退款。
11. 标记退款中 / 已退款。
12. 调用 PaymentOrderRepository。
13. 调用 OrderProvider / PayChannelProvider。
```

### 3. 建议领域服务方法

建议将 `PaymentDomainService` 调整为更贴近用例的粗粒度接口：

```text
PaymentOrder createPayment(CreatePaymentCommand command);
PayNotifyResult handleAlipayNotify(Map<String, String> params);
PaymentOrder refundPayment(RefundPaymentCommand command);
PaymentOrder queryByPaymentNo(String paymentNo);
PaymentOrder queryByOrderId(Long orderId);
```

其中 `CreatePaymentCommand`、`RefundPaymentCommand` 是支付服务内部 domain/application 参数对象，不是 MQ Command，也不一定要放 api。

如果不想新增内部 command 类，也可以先使用方法参数：

```text
PaymentOrder createPayment(Long orderId, String channel, Long userId);
PayNotifyResult handleAlipayNotify(Map<String, String> params);
PaymentOrder refundPayment(Long orderId, String refundNo, String refundReason);
```

### 4. 支付成功返回结果

为解决重复回调导致重复发 MQ 的问题，建议新增领域返回对象：

```text
PayNotifyResult
```

字段：

```text
PaymentOrder paymentOrder
boolean statusChanged
```

语义：

- `statusChanged = true`：本次回调成功将支付单从 `PAYING` 改为 `SUCCESS`，可以发布 `PaymentSuccessEvent`。
- `statusChanged = false`：支付单此前已成功或状态未发生变化，不应重复发布 MQ。

---

## 七、MQ 消息契约改造

### 1. 本项目采用 Event / Command 分野

从 v2.0 开始，支付服务遵守以下消息契约规则：

```text
Event：表示已经发生的业务事实，由事实发生方定义。
Command：表示要求目标服务执行动作，由命令处理方 / 能力提供方定义。
DTO：用于 RPC / HTTP / 查询入参出参，不作为 MQ 消息默认命名。
```

注意：

- `AlipayNotifyCommandDTO` 是 RPC DTO，不是 MQ Command。
- `RefundPaymentCommandDTO` 是 RPC DTO，不是 MQ Command。
- `PaymentSuccessEvent` 是 MQ Event。

### 2. PaymentSuccessEvent 迁移

当前位置：

```text
payment-domain/src/main/java/com/github/chenzm77/payment/domain/event/PaymentSuccessEvent.java
```

目标位置：

```text
payment-api/src/main/java/com/github/chenzm77/payment/api/event/PaymentSuccessEvent.java
```

定义方：

```text
payment 服务
```

原因：

```text
支付成功是 payment 服务确认并产生的业务事实，因此 PaymentSuccessEvent 由 payment 服务定义。
```

消费者：

```text
order 服务
inventory 服务
后续其他需要感知支付成功的服务
```

消费者必须依赖：

```text
group-buy-market-payment-api
```

禁止消费者自己定义：

```text
OrderPaymentSuccessEvent
PaymentSuccessDTO
PaymentPaidMessage
```

### 3. PaymentSuccessEvent 字段建议

保留当前必要字段：

```text
orderId
paymentNo
```

建议补充：

```text
eventId
occurredAt
```

可选补充：

```text
amount
channel
channelOrderNo
```

v2.0 最小字段建议：

```text
eventId      事件唯一 ID，用于消费者幂等
orderId      订单 ID
paymentNo    支付单号
occurredAt   事件发生时间
```

如果当前消费者需要金额或渠道，再补充：

```text
amount
channel
channelOrderNo
```

### 4. 发布位置

推荐：

```text
PaymentApplicationService
-> 调用 PaymentDomainService.handleAlipayNotify
-> 如果 PayNotifyResult.statusChanged == true
-> 发布 PaymentSuccessEvent
```

不推荐：

```text
PaymentDomainServiceImpl 直接发送 MQ
```

理由：

- domain service 负责业务状态流转；
- application service 负责用例事务和对外集成事件发布；
- infrastructure 负责 RocketMQ 技术实现。

### 5. Publisher 命名

当前：

```text
DomainEventPublisher
RocketMqDomainEventPublisher
```

但当前发布的是跨服务 MQ Event，不是纯领域内部事件。

v2.0 推荐改为：

```text
IntegrationEventPublisher
RocketMqIntegrationEventPublisher
```

位置建议：

```text
payment-app 或 payment-domain 定义 IntegrationEventPublisher 接口
payment-infrastructure 实现 RocketMqIntegrationEventPublisher
```

如果为了降低改造成本，v2.0 可以先保留 `DomainEventPublisher` 名称，但必须满足：

```text
PaymentSuccessEvent 使用 payment-api/api.event 类型
```

后续再统一重命名 publisher。

---

## 八、配置类迁移

### 1. 当前位置

```text
payment-infrastructure/config/PaymentConfig.java
payment-infrastructure/config/AlipaySandboxProperties.java
```

### 2. 目标位置

```text
payment-app/src/main/java/com/github/chenzm77/payment/app/config/PaymentConfig.java
payment-app/src/main/java/com/github/chenzm77/payment/app/config/AlipaySandboxProperties.java
```

### 3. 需要同步调整

1. 修改 package：

```text
com.github.chenzm77.payment.app.config
```

2. 修改 `AlipaySandboxProviderImpl` 的 import：

```text
com.github.chenzm77.payment.app.config.AlipaySandboxProperties
```

3. 检查 Maven 依赖。

如果 `PaymentConfig` 迁到 app 后需要创建 `AlipayClient`，则 `payment-app/pom.xml` 需要引入：

```text
com.alipay.sdk:alipay-sdk-java
```

4. 检查是否出现循环依赖。

必须保证最终没有：

```text
payment-app -> payment-infrastructure -> payment-app
```

如果出现循环依赖，优先调整启动模块依赖，而不是把配置类放回 infrastructure。

---

## 九、代码级问题修复

### 1. 修正 markPaying 参数名

当前语义错误：

```text
markPaying(Long paymentId, ...)
```

实际内部按 orderId 查询：

```text
paymentOrderRepository.findByOrderId(paymentId)
```

目标：

```text
markPaying(Long orderId, String payForm, String payUrl, String rawResponse)
```

### 2. 修正 markRefunded 参数名

当前语义错误：

```text
markRefunded(Long paymentId, ...)
```

实际内部按 orderId 查询。

目标：

```text
markRefunded(Long orderId, String rawResponse)
```

### 3. 支付宝回调参数校验

验签成功后，应校验关键字段：

```text
out_trade_no
trade_no
trade_status
total_amount
app_id
```

如果配置了 sellerId，也校验：

```text
seller_id
```

### 4. 金额校验

继续保留：

```text
支付单金额 fen -> yuan
与支付宝 total_amount 比较
```

注意金额比较必须使用字符串规范化或 `BigDecimal`，不要使用 double。

### 5. 重复回调幂等

支付成功回调必须做到：

```text
只有 PAYING -> SUCCESS 的那一次状态变更可以发布 PaymentSuccessEvent。
已经 SUCCESS 的重复回调只返回 success，不重复发 MQ。
```

---

## 十、退款链路 v2.0 范围

支付服务当前已有退款能力：

```text
refundPayment(RefundPaymentCommandDTO request)
```

v2.0 本次不强制扩展退款 MQ 消息。

原因：

- 退单 / 退款服务链路尚未最终梳理；
- 退款中、退款成功到底由支付服务发 Event，还是由退单服务统一发 Event，需要等退单服务设计确定；
- 不要在支付服务里提前制造新的跨服务消息。

当前只要求：

```text
1. 退款 RPC 保持可用。
2. 退款状态流转保持一致。
3. 不新增 PaymentRefundedEvent，除非退单服务设计已确认需要由 payment 服务发布。
```

后续如果确认由支付服务发布退款事件，则按 Event 规则定义：

```text
payment-api/api.event/PaymentRefundedEvent
```

因为“支付渠道退款成功”这一事实由 payment 服务确认。

---

## 十一、建议实施顺序

### 阶段一：入口 RPC 化

```text
1. 新增 AlipayNotifyCommandDTO。
2. IPaymentService 增加 handleAlipayNotify。
3. PaymentServiceRpc 实现 handleAlipayNotify。
4. PaymentApplicationService 改为接收 AlipayNotifyCommandDTO 或内部转换 params。
5. 删除 PaymentNotifyController。
6. 清理 payment-trigger 中 HTTP Controller 相关依赖。
```

### 阶段二：MQ 契约试点

```text
1. 在 payment-api 新建 api.event 包。
2. 将 PaymentSuccessEvent 迁移到 payment-api/api.event。
3. 删除或废弃 payment-domain/event/PaymentSuccessEvent。
4. 调整 PaymentApplicationService / Publisher import。
5. RocketMQ publisher 发送 api.event.PaymentSuccessEvent。
6. 为 order / inventory 后续消费预留依赖方式：consumer 依赖 payment-api。
```

### 阶段三：收敛 application service

```text
1. PaymentApplicationService 移除 OrderProvider 注入。
2. PaymentApplicationService 移除 PayChannelProvider 注入。
3. PaymentDomainServiceImpl 注入并调用 OrderProvider、PayChannelProvider、PaymentOrderRepository。
4. PaymentDomainService 提供粗粒度用例方法。
5. PaymentApplicationService 只做 DTO 转换、事务入口、事件发布。
```

### 阶段四：配置迁移

```text
1. PaymentConfig 迁移到 payment-app/config。
2. AlipaySandboxProperties 迁移到 payment-app/config。
3. 修改 package 和 import。
4. 调整 payment-app / payment-infrastructure pom。
5. 确认无循环依赖。
```

### 阶段五：幂等与一致性补强

```text
1. 新增 PayNotifyResult，标记 statusChanged。
2. 只有 statusChanged = true 才发布 PaymentSuccessEvent。
3. 支付成功 Event 增加 eventId / occurredAt。
4. 消费端后续按 eventId 或 paymentNo 做幂等。
5. outbox 作为后续优化，不作为 v2.0 必做项。
```

---

## 十二、验收标准

Payment Service v2.0 完成后，应满足：

```text
[ ] payment 服务不存在任何 Controller。
[ ] PaymentNotifyController 已删除或不再被注册。
[ ] IPaymentService 暴露 handleAlipayNotify RPC 方法。
[ ] 业务网关可以通过 RPC 调用支付回调能力。
[ ] PaymentApplicationService 不再直接注入 OrderProvider。
[ ] PaymentApplicationService 不再直接注入 PayChannelProvider。
[ ] repository 和 acl 调用统一由 PaymentDomainServiceImpl 组织。
[ ] PaymentConfig 已迁移到 payment-app/config。
[ ] AlipaySandboxProperties 已迁移到 payment-app/config。
[ ] PaymentSuccessEvent 已迁移到 payment-api/api.event。
[ ] payment-domain 不再保留跨服务 PaymentSuccessEvent。
[ ] 支付成功消息发送使用 payment-api/api.event.PaymentSuccessEvent。
[ ] 重复支付宝成功回调不会重复发布 PaymentSuccessEvent。
[ ] markPaying / markRefunded 参数命名与实际 orderId 查询语义一致。
[ ] payment 模块编译通过。
```

---

## 十三、给 AI 的执行提示词

可以直接将以下提示词喂给 AI 执行支付服务 v2.0 改造：

```text
请根据《Payment Service v2.0 Coding 文档》改造 group-buy-market-payment 服务。

核心要求：
1. 支付服务不得暴露 Controller，删除 PaymentNotifyController，将支付宝回调改为 IPaymentService 的 Dubbo RPC 方法 handleAlipayNotify。
2. 新增 AlipayNotifyCommandDTO，业务网关负责 HTTP 到 RPC 的协议转换，支付服务不直接依赖 HttpServletRequest。
3. 收敛 PaymentApplicationService，不允许 application service 直接调用 OrderProvider、PayChannelProvider。repository 和 acl 调用统一由 PaymentDomainServiceImpl 组织。
4. PaymentApplicationService 只负责 RPC DTO 转换、事务入口、调用 domain service、发布跨服务 MQ Event。
5. 采用 Event / Command 分野：Event 表示已经发生的业务事实，由事实发生方定义；Command 表示要求目标服务执行动作，由命令处理方定义；DTO 只用于 RPC/HTTP/查询入参出参。
6. 将 PaymentSuccessEvent 从 payment-domain/domain.event 迁移到 payment-api/api.event，因为支付成功是 payment 服务产生的业务事实。
7. 支付成功 MQ producer 必须发送 payment-api/api.event.PaymentSuccessEvent，后续 order、inventory 消费者依赖 payment-api，不得自定义重复消息类。
8. 迁移 PaymentConfig 和 AlipaySandboxProperties 到 payment-app/config，并同步修复 import 和 Maven 依赖，避免循环依赖。
9. 修正 markPaying、markRefunded 参数命名，将 paymentId 改为 orderId。
10. 支付宝成功回调必须幂等，只有 PAYING -> SUCCESS 的真实状态变更才允许发布 PaymentSuccessEvent。
11. 每完成一组改造后检查编译错误、import、pom 依赖和分层依赖方向。

请不要扩大到退款事件设计，PaymentRefundedEvent 是否由支付服务发布等退单服务梳理完成后再统一决定。
```
