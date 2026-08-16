# 创建订单链路 TCC 可靠性设计（最新定稿）

> 文档性质：创建订单主链路的目标架构、现状审查、设计理由与实施边界。
>
> 适用范围：`order`、`inventory`、`marketing`、`groupbuy` 四个服务；`goods` 只作为只读商品与活动信息提供方，不是 TCC 参与者。
>
> 重要说明：本文描述的是下一版目标，不等于当前代码现状，也不是逐文件 Coding 文档。正式编码前应以本文冻结业务语义，再单独生成全量 Coding 文档。

---

## 1. 最终结论

创建订单链路定义为：

> **由 Order 服务在 Application 层手动编排、以创建订单流程表保存全局决策、同步 RPC 执行 Try、通过 Outbox + MQ 异步执行 Confirm/Cancel 的业务型 TCC。**

这个方案的关键不是套用 TCC 名词，而是明确下面几条不变量：

1. `requestId` 是客户端持有的“创建订单请求幂等键”。
2. `orderId` 由 Order 服务端生成，是订单和内部 TCC 分支的稳定业务标识。
3. 第一次收到 `requestId` 时，Order 就生成 `orderId`，并在流程表中永久绑定二者。
4. 同一个 `requestId` 的所有重试必须取得同一个 `orderId`。
5. 同一个 `requestId` 携带不同请求指纹时必须拒绝，不能当作重试。
6. 库存、券和团位的 Try 使用同步 RPC，因为 Order 必须立即知道资源竞争结果。
7. 所有适用的 Try 成功，并且 Order 本地“订单 + 流程提交决定 + Outbox”事务提交后，订单即创建成功。
8. 这个提交点之后不能再因为某个内部 Confirm 暂时失败而把订单改判为创建失败。
9. Confirm 和 Cancel 是最终决定的传播，可以通过 MQ 异步执行、重复执行和故障恢复。
10. 每个资源服务都保存一条以 `orderId` 唯一标识的订单级参与记录，并用本地状态机解决幂等、空回滚和悬挂。
11. 订单可以包含同一 SPU 下多个 SKU；拼团活动属于 SPU，一个拼团订单无论包含几个 SKU，都只占一个团位、对应一个 `TeamMember`。
12. Order 的超时任务负责做全局提交或放弃决策；资源服务不得仅凭“本地预留超时”盲目释放资源。

全局流程只需要三个状态：

```text
TRYING
  ├── Order 本地提交成功 ──> COMMITTED
  └── 决定放弃创建 ───────> ABORTED
```

其中：

- `COMMITTED` 表示 Order 已经持久化订单并作出不可逆的全局提交决定。
- `ABORTED` 表示本次 `requestId/orderId` 已经放弃，后续迟到 Try 必须被拒绝。
- 不再由 Order 聚合三个 Confirm 的完成情况，因此不需要中央 `CONFIRMING -> SUCCESS` 状态。
- 参与者是否已经在某一毫秒完成本地 Confirm，是最终一致性问题，不改变订单已经创建成功的事实。

---

## 2. 为什么创建订单接口如此复杂

普通接口通常只写一个服务的数据库，或者只通过 RPC 读取其他服务的数据。它们可以依赖一个本地事务完成原子性。

创建订单不同。它要在订单真正存在之前竞争三个分散资源：

| 资源 | 主权服务 | 是否必需 |
|---|---|---|
| 多个 SKU 的库存及活动额度 | inventory | 所有订单必需 |
| 用户选择的券 | marketing | 选择券时必需 |
| 拼团团位 | groupbuy | 拼团订单必需 |

这三个动作都是跨服务写操作。RPC 可能出现：

```text
下游事务已经提交
→ 响应在返回途中丢失、超时或 Order 崩溃
→ Order 无法仅凭本次 RPC 结果判断下游有没有执行成功
```

因此困难不是“创建一张订单表”，而是同时处理：

- 请求重试；
- RPC 结果不确定；
- Order 编排者崩溃；
- 部分资源已经预占；
- MQ 重复、延迟和乱序；
- Cancel 先于 Try 到达；
- Cancel 后迟到 Try；
- 订单创建后的支付、取消、退款继续影响同一批资源。

单体系统可以把这些写操作放进一个数据库事务。微服务拆开后，只能把原子性改造成：

> **持久化全局决策 + 参与者本地事务 + 幂等状态机 + 消息最终送达 + 超时恢复。**

---

## 3. 三种标识的职责

### 3.1 requestId

`requestId` 由前端生成，表示一次用户下单意图。

它解决的是创建订单接口入口处的幂等：

- 用户双击；
- 客户端超时重试；
- 网关重试；
- 页面在结果不确定时再次提交。

它必须：

- 与已认证的 `userId` 一起校验归属；
- 在 Order 流程表建立唯一约束；
- 与标准化后的请求指纹绑定；
- 在客户端结果不确定时继续保留，而不是请求一超时就清除。

前端 `localStorage` 只是体验优化，不能承担后端正确性。

### 3.2 orderId

`orderId` 由 Order 服务端在首次创建流程记录时生成，而不是等到三个 Try 之后插入订单表时才生成。

它是：

- Order 聚合的内部唯一标识；
- 三个资源服务内部参与记录的唯一键；
- Try、Confirm、Cancel 的业务幂等键；
- 后续支付、取消、退款和履约事件关联订单的主键。

`orderId` 一旦和 `requestId` 绑定，不允许更换。重试可以重复执行流程，但不能重新生成订单 ID。

具体 ID 生成可以由 Order 内部的 Long 型 ID 生成器完成。架构只要求“服务端生成、首次绑定、此后稳定”，不依赖订单表先落库。

### 3.3 orderNo

`orderNo` 是展示和客服使用的业务编号，不承担内部 TCC 幂等职责，也不替代 `orderId`。

最终关系是：

```text
客户端 requestId
        ↓
Order 创建流程表
        ↓
稳定的服务端 orderId
        ↓
订单、库存参与记录、用券参与记录、拼团参与记录
```

---

## 4. 最原始方案的价值与问题

### 4.1 原始方案中正确的部分

最初的设计已经包含很多正确思想：

- 前端生成 `requestId`，避免同一订单意图被重复提交；
- Order 在创建订单前按 `requestId` 查重；
- inventory、marketing、groupbuy 的预占接口都按 `requestId` 幂等；
- 某个 RPC 失败时补偿前面已经执行的资源；
- 资源服务设置超时任务，清理 Order 崩溃后留下的幽灵预占；
- Order 作为下单用例的编排者，而不是把跨服务流程塞进订单 Domain Service。

这些思想构成了现在方案的基础，并不是错误设计。

### 4.2 原始方案的根本限制

原始方案没有持久化的全局流程记录，`requestId` 只有等订单真正创建后才能在订单表中找到。

因此 Order 如果在 Try 阶段崩溃且客户端不再重试，系统缺少一个权威事实回答：

```text
这次下单还在执行？
已经决定放弃？
哪些资源可能已经预占？
迟到的 Try 还允不允许执行？
```

调用栈中的 `try/catch` 只能处理进程仍然存活时的已知异常，不能处理 JVM 直接退出。

### 4.3 预占后才生成 orderId 带来的额外复杂度

原始方案先用 `requestId` 预占，三个 Try 全部完成后才插入订单并生成 `orderId`。因此还需要三个同步 RPC：

```text
inventory.bindOrder(requestId, orderId)
marketing.bindOrder(requestId, orderId)
groupbuy.bindOrder(requestId, orderId)
```

这产生了新的失败窗口：

```text
订单已经插入
inventory bind 成功
groupbuy bind 成功
marketing bind 前 Order 崩溃
```

此时订单究竟算成功还是失败变得很难判断。为了修复这个窗口，代码又不得不增加 `CREATING`、逐步 checkpoint、同步 Confirm 重试和复杂补偿。

真正的简化点不是删掉可靠性，而是把 `orderId` 提前生成并在 Try 时直接交给参与者。这样资源从一开始就知道自己属于哪张订单，不再存在“订单创建后再补绑 orderId”的同步阶段。

---

## 5. 当前代码现状审查

## 5.1 Order 当前做对的部分

当前代码引入了 `t_order_create_saga`、`OrderCreationSaga`、`OrderCreationProcess` 和独立短事务组件，这些改进是有价值的：

- 流程记录同时承担服务端幂等记录和崩溃恢复依据；
- 保存了请求指纹，能够拒绝同一 `requestId` 的不同请求；
- RPC 不被包进 Order 本地数据库长事务；
- 本地 checkpoint 使用短事务；
- 普通订单和拼团订单的策略模式仍然保留；
- Outbox 已经可以在本地事务内可靠写入消息。

所以本次不是推倒重来，而是保留这些正确基础，删除由“orderId 生成过晚”引出的复杂步骤。

## 5.2 Order 当前存在的问题

当前 `OrderCreationProcess` 的实际流程是：

```text
按 requestId 创建 Saga
→ 券预占
→ 单 SKU 库存预占
→ 团位预占
→ 插入 CREATING 订单，此时才得到 orderId
→ 三个同步 bind RPC
→ Order 改为 CREATED
→ Saga COMPLETED
```

问题包括：

1. `orderId` 生成太晚，参与者必须先按 `requestId` 预留、再同步绑定 `orderId`。
2. `lastCompletedStep` 只能记录 Order 收到了哪个 RPC 响应，不能证明未记录的步骤一定没成功。
3. 三次同步 bind 把已经可以成功的订单重新暴露在远程技术故障下。
4. `executeForward` 中任意异常都会进入补偿，包括订单已经插入但某个 bind 暂时失败的情况。
5. 当前允许把 `CREATING` 订单改成 `CREATE_FAILED`，与“订单本地提交后不能因内部技术错误失败”的共识冲突。
6. 补偿主要靠同步 RPC；目标方案应先持久化 ABORT 决策和 Outbox，再异步送达 Cancel。
7. `OrderCreationCompensationJob` 只扫描 `COMPENSATING`，不会处理 Order 崩溃后长期停留在 `STARTED` 的流程。
8. 流程没有完整执行租约，无法严密仲裁客户端重试与后台超时任务的并发。
9. `CreateOrderCommandDTO`、`Order` 和计价模型都只有单个 `skuId/quantity`，不支持同一 SPU 多 SKU。
10. 重试时会根据当前商品和券状态重新报价；如果第一次请求已经预占部分资源后价格配置发生变化，同一个创建流程可能得到不同报价。创建流程需要冻结首次权威报价，而不是在每次恢复时重新定义订单金额。

## 5.3 Inventory 当前存在的问题

当前 `OrderInventory` 一行直接保存：

```text
requestId + orderId + skuId + activityId + quantity + status
```

它的优点是已经把订单库存生命周期做成了状态机，并且库存、活动额度和状态更新位于 Inventory 本地事务中。

但目标方案下存在以下问题：

1. 一行只能表示一个 SKU，无法描述一单多个 SKU。
2. Try 仍以 `requestId` 为键，`orderId` 需要后续 bind。
3. 重复 Try 没有校验完整资源指纹，同一个键携带不同 SKU/数量时可能错误复用旧结果。
4. Cancel 找不到记录时直接返回，没有创建取消墓碑，无法解决空回滚。
5. Cancel 返回后迟到 Try 仍然可能创建预占，存在悬挂。
6. 幽灵锁扫描按本地创建时间直接释放，可能与 Order 已经作出的 COMMITTED 决策冲突。

## 5.4 Marketing 当前存在的问题

当前 `UserCoupon` 同时承担：

- 用户拥有的券资源；
- 创建订单预留记录；
- 订单绑定记录；
- 使用和退款恢复状态。

这种做法在单次正常流程中能工作，但无法完整承担订单参与者职责：

1. Cancel 先到且 Try 未到时，没有订单级记录可写取消墓碑。
2. 一张券释放或退款恢复后可能再次被其他订单使用，`UserCoupon` 不能清晰保存每次订单参与历史。
3. 当前仍按 `reservationRequestId` 查预留并同步 bind `orderId`。
4. Mapper 虽然有 `version` 字段，但更新没有 `WHERE version = ?`，并发状态变更可能相互覆盖。
5. `use/release` 必须严格校验券当前绑定的 `orderId`，不能只凭 `userCouponId` 改状态。
6. 当前没有完整的预留超时对账机制。

## 5.5 Groupbuy 当前存在的问题

当前代码已经有正确雏形：

- `TeamMember.role = LEADER/MEMBER`；
- 开团创建 `GroupTeam + TeamMember`；
- 参团 CAS 增加 `lockedCount`；
- 团长下单失败时尝试关闭团队；
- `TeamMember` 后续承接支付、取消、退款和成团状态。

但仍存在以下问题：

1. Try 仍按 `requestId` 幂等，`orderId` 后续同步绑定。
2. Cancel 找不到 `TeamMember` 时直接返回，不能留下空回滚墓碑。
3. 对于开团，Cancel 先于 Try 到达时甚至还不存在 `teamId/teamMemberId`，不能伪造一条完整 `TeamMember` 来承担墓碑。
4. `TeamMember` 多数状态方法没有前置状态校验，Mapper 更新也缺少充分 CAS，重复或并发事件可能重复修改团队计数。
5. 开团 Try 阶段就把团队加入 Redis 排名并发布公开事件，临时团队泄漏到了公开读模型。
6. `GroupTeam.isJoinable()` 允许加入 `WAIT_LEADER_ORDER` 的临时团，团长订单创建失败时可能已经有其他成员加入。
7. 当前 `GroupTeam` 绑定一个 `skuId`，但项目真实语义是“拼团活动属于 SPU”。团队边界应由 `activityId` 决定，订单内部多个 SKU 不应影响一单一团位。
8. 当前本地幽灵占位超时会直接取消，未来必须服从 Order 的全局决策，不能独立推翻已提交订单。

---

## 6. 目标模型：Order 的创建订单流程表

原 `t_order_create_saga` 改名为：

```text
t_order_create_process
```

对应模型建议改名为：

```text
OrderCreationProcessState
OrderCreationProcessRepository
```

它不是订单领域聚合，而是 Application 层长流程的持久化状态。

建议字段：

| 字段 | 作用 |
|---|---|
| `id` | 本地流程主键 |
| `request_id` | 客户端请求幂等键，唯一 |
| `order_id` | 首次创建流程时生成，非空且唯一 |
| `user_id` | 防止跨用户复用 requestId |
| `order_type` | NORMAL / GROUP_BUY |
| `user_coupon_id` | 可空，用于识别 Marketing 是否参与 |
| `group_action` | 可空，OPEN_TEAM / JOIN_TEAM |
| `target_team_id` | 参团时的目标 teamId，可空 |
| `request_fingerprint` | 标准化请求指纹 |
| `request_snapshot_json` | 规范化后的订单项、地址、活动和资源选择快照 |
| `price_snapshot_json` | 首次权威计价结果，恢复时继续使用 |
| `payable_amount` | 最终应付金额的便捷查询字段 |
| `status` | TRYING / COMMITTED / ABORTED |
| `owner_token` | 当前前台执行者租约令牌 |
| `lease_until` | 当前执行租约到期时间 |
| `failure_code/reason` | ABORTED 原因和排查信息 |
| `version` | CAS 乐观锁 |
| `create_time/update_time` | 时间字段 |

不再把以下内容作为正确性的核心：

- `COUPON_RESERVED`；
- `INVENTORY_RESERVED`；
- `GROUP_RESERVED`；
- `RESOURCES_BINDING`；
- 依赖本地记录了哪些步骤来决定只取消其中几个参与者。

原因是 RPC 成功但响应丢失时，Order 可能没有 checkpoint，而参与者实际上已经 Try 成功。Abort 时应对所有适用参与者传播 Cancel，由参与者自己根据 `orderId` 幂等处理。

资源 ID 可以保留作诊断字段，但不能决定正确性。

---

## 7. 首次请求、并发请求和重试

### 7.1 首次请求

Order 先完成请求格式标准化和无副作用校验，然后在一个短事务中：

```text
生成服务端 orderId
插入 t_order_create_process
绑定 requestId + orderId + userId + requestFingerprint
保存规范化请求快照和首次权威价格快照
status = TRYING
写入 ownerToken 和 leaseUntil
```

流程记录提交后，才允许执行远程 Try。

价格快照一旦进入流程表，本次 `requestId/orderId` 的后续重试必须继续使用该快照。不能因为商品价格、活动配置或券展示信息在重试期间发生变化，就让同一个订单创建意图得到另一组金额。价格快照可以设置业务有效期；超过有效期仍未提交时，由 Order 将流程 ABORTED，客户端使用新 `requestId` 重新报价下单。

### 7.2 并发插入同一个 requestId

依赖 `request_id` 唯一索引仲裁：

- 一个请求插入成功；
- 其他请求捕获唯一键冲突并重新读取赢家记录；
- 所有请求最终取得同一个 `orderId`。

不能因为并发插入失败而重新生成并使用另一个订单 ID。

### 7.3 重试状态处理

| 流程状态 | 重试处理 |
|---|---|
| `COMMITTED` | 直接按稳定 `orderId` 返回已创建订单 |
| `ABORTED` | 返回本次请求已经失败；重新下单必须使用新 requestId |
| `TRYING` 且租约仍有效 | 说明另一个执行者可能仍在推进，返回处理中或短暂等待 |
| `TRYING` 且租约已过期 | CAS 获取新租约，重新执行所有适用的幂等 Try |

`requestFingerprint` 必须至少覆盖：

```text
userId
spuId
按 skuId 排序并合并后的 items[skuId, quantity]
addressId
orderType
activityId
groupAction
teamId
userCouponId
expectedPayableAmount（如果保留）
```

---

## 8. 多 SKU 订单模型

业务约束确定为：

- 一个订单只属于一个 SPU；
- 一个订单可以包含该 SPU 下多个 SKU；
- 相同 SKU 在进入领域模型前合并数量；
- 拼团活动属于 SPU；
- 拼团订单内的 SKU 都必须属于同一个活动允许购买的活动项；
- 一个拼团订单无论包含几个 SKU，都只对应一个 `TeamMember`、占一个团位。

Order 聚合目标结构：

```text
Order
  ├── orderId
  ├── spuId
  ├── orderType / activityId / teamId / teamMemberId
  ├── 订单级金额、券、地址、状态
  └── List<OrderItem>
        ├── skuId
        ├── quantity
        ├── originalUnitPrice
        ├── dealUnitPrice
        ├── originalSubtotal
        ├── activityDiscountSubtotal
        └── dealSubtotal
```

数据库目标：

```text
t_order                 订单头，一单一行
t_order_item            SKU 明细，一单多行
```

原 `t_order.sku_id/quantity` 不再作为权威字段。迁移期可以保留兼容镜像，但新逻辑只能以 `t_order_item` 为准。

计价顺序：

```text
逐项校验 SKU 归属同一 SPU
→ 逐项计算原价和活动价
→ 汇总商品原价和活动优惠
→ 在订单总金额上使用一张 SPU 券
→ 得到最终 payableAmount
```

Goods 仍然是只读协作者，不参与 TCC。为了避免 N 次 RPC，后续 Coding 可以增加同一 SPU 下多 SKU 的批量校验/报价接口；这不会改变本文的分布式事务边界。

---

## 9. 正常创建流程

### 9.1 Try 前校验

在产生资源副作用前完成：

- 用户身份和请求格式校验；
- SKU 去重合并；
- 所有 SKU 属于同一 SPU；
- 活动和活动项有效；
- 开团/参团参数有效；
- 服务端权威计价；
- `expectedPayableAmount` 校验；
- 请求指纹计算。

首次权威报价和规范化请求要与流程记录一起持久化。恢复 `TRYING` 时，先校验客户端请求指纹，再使用流程表中的快照继续 Try；不能重新计算并覆盖原快照。

只读 RPC 可以重试，不属于 TCC 写分支。

### 9.2 同步 Try

Order 使用已经生成的 `orderId` 调用所有适用参与者：

```text
inventory.reserve(orderId, spuId, activityId, items[])

选择券时：
marketing.reserveCoupon(orderId, userId, userCouponId, spuId, baseAmount)

拼团订单时：
groupbuy.reserveSeat(orderId, userId, activityId, groupAction, teamId)
```

第一版实现可以继续顺序调用，保证代码可读性。协议正确性不能依赖固定顺序，因此未来改并行不需要重新设计。

每个 Try 都必须在参与者自己的本地事务中完成：

```text
创建/读取订单级参与记录
+ 校验资源指纹
+ 修改真实资源
+ 保存参与状态
```

### 9.3 作出提交决定

全部适用 Try 成功后，Order 开启一个本地事务：

```text
BEGIN

1. 插入 t_order，使用流程表中已经生成的 orderId
2. 插入全部 t_order_item
3. Process: TRYING -> COMMITTED（CAS）
4. Outbox 写入 OrderCreationCommitted
5. Outbox 写入延时取消未支付订单命令

COMMIT
```

这个事务是全局提交决策点：

- 事务回滚：订单不存在，仍可作出 ABORT 决策。
- 事务提交：订单一定存在、流程一定 COMMITTED、Confirm 事件一定存在于 Outbox。

事务提交后直接向客户端返回订单创建成功，不再同步等待三个参与者 Confirm。

订单可以直接以 `CREATED` 状态插入，不再需要由同步 bind 阶段引出的 `CREATING -> CREATED`。

### 9.4 异步 Confirm

Outbox Dispatcher 发送：

```text
order.event.topic : OrderCreationCommitted
```

Inventory、Marketing、Groupbuy 使用不同 consumer group 订阅同一事件，各自完成本地 Confirm。

Confirm 不再接收 `requestId`，只使用稳定 `orderId`。

---

## 10. 创建失败与异步 Cancel

在 Process 仍为 `TRYING` 时，以下情况可以决定放弃：

- 库存或活动额度不足；
- 券不可用；
- 团已满或不能加入；
- Try RPC 多次超时，Order 决定本次创建失败；
- Order 本地创建事务失败；
- Order 崩溃后流程长期无执行者且租约过期。

放弃时 Order 在一个本地事务中：

```text
BEGIN

1. Process: TRYING -> ABORTED（CAS）
2. 写 Outbox: OrderCreationAborted

COMMIT
```

然后可以立即向客户端返回失败。资源释放通过 Outbox + MQ 最终完成，不再要求当前请求线程同步等完三个 Cancel。

所有适用参与者都接收 Cancel。不能只取消 Order 认为已经成功的步骤，因为 RPC 超时可能意味着“下游成功、响应丢失”。

---

## 11. TCC 参与者的统一规则

三个服务不需要复制完全相同的表结构和状态枚举，但必须遵守同一协议。

### 11.1 一对一到底指什么

与订单一对一的是：

> **该资源服务参与这张订单创建流程的订单级记录。**

实际资源可以是一对多或多对一：

- 一个订单库存参与记录对应多个 SKU 明细；
- 一个订单用券记录对应一张用户券；
- 一个订单拼团参与记录对应一个 TeamMember，而多个 TeamMember 共享一个 GroupTeam。

### 11.2 必需字段

每个订单级参与记录至少具有：

```text
orderId（唯一）
resourceFingerprint
status
version
createTime/updateTime
```

### 11.3 状态行为

| 当前情况 | Try | Confirm | Cancel |
|---|---|---|---|
| 不存在记录 | 创建记录并预占 | 协议异常；适用参与者不应缺少 Try | 创建 CANCELLED 墓碑 |
| 已 Try 且指纹一致 | 返回首次结果 | 正常 Confirm | 释放资源并取消 |
| 已 Try 但指纹不同 | 拒绝 | 不适用 | 按原记录取消 |
| 已 Confirm | 返回原结果 | 幂等成功 | 不能按创建失败回滚；后续订单取消走业务释放事件 |
| 已 Cancel | 拒绝迟到 Try | 拒绝并告警 | 幂等成功 |

### 11.4 空回滚、悬挂和幂等

三个 Try 即使第一版顺序执行，也必须正确处理下面的并发：

```text
Try RPC 仍在网络中
→ 另一个 Try 失败
→ Order 提交 ABORTED 并发送 Cancel
→ Cancel 先抵达某个参与者
→ 原 Try 后抵达
```

参与者处理方式：

```text
Cancel 先到：按 orderId 插入 CANCELLED 墓碑
Try 后到：读取墓碑，拒绝预占
```

并发正确性依赖：

- `order_id` 唯一约束；
- Try/Confirm/Cancel 本地事务；
- 状态 CAS 或行锁；
- 资源变更与状态变更同一事务；
- 重复消息不重复增减库存、券状态或团队计数。

---

## 12. Inventory 目标设计

## 12.1 表结构

### t_order_inventory

一单一行，承担库存参与者状态和空回滚墓碑：

```text
id
order_id                  UNIQUE NOT NULL
spu_id                    空回滚时可空
activity_id               可空
resource_fingerprint      空回滚时可空，Try 后非空
status
cancel_reason
version
create_time
update_time
```

### t_order_inventory_item

一单多行，记录具体库存资源：

```text
id
order_inventory_id
sku_id
quantity
create_time
update_time

UNIQUE(order_inventory_id, sku_id)
```

同一请求里的相同 SKU 先合并，因此一个订单库存记录下同一 SKU 只出现一次。

## 12.2 状态建议

```text
RESERVED                 Try 成功，库存与活动额度已经锁定
ORDER_CONFIRMED          收到 OrderCreationCommitted
SOLD                     支付成功，locked -> sold/used
RELEASED                 未支付订单取消，锁定量返回可售
REFUNDED                 退款成功，售出量返回可售
CREATION_CANCELLED       创建阶段取消或空回滚墓碑
```

## 12.3 Try

一个批量 RPC 处理所有 SKU，并在一个 Inventory 本地事务中：

1. 按 `orderId` 查询订单库存总表。
2. `CREATION_CANCELLED` 则拒绝迟到 Try。
3. 已 `RESERVED/ORDER_CONFIRMED` 且指纹一致则幂等返回。
4. 按 `skuId` 固定顺序锁库存，降低多 SKU 并发死锁概率。
5. 拼团订单同时锁各 SKU 对应的活动额度。
6. 任意一项不足，整个本地事务回滚。
7. 全部成功后保存总表和所有明细。

## 12.4 Confirm/Cancel 与后续状态

- Confirm 只需要 `orderId`，明细从本地表读取。
- 创建阶段 Cancel：`RESERVED -> CREATION_CANCELLED`，释放全部明细。
- 空回滚 Cancel：插入无明细的 `CREATION_CANCELLED`。
- 支付成功：`ORDER_CONFIRMED -> SOLD`。
- 未支付订单取消：`ORDER_CONFIRMED -> RELEASED`。
- 退款成功：`SOLD -> REFUNDED`。

如果未来支持部分退款，需要在 item 层增加退款数量或独立库存变更流水；本次不把“部分退款”复杂度提前塞进总状态。

---

## 13. Marketing 目标设计

## 13.1 为什么不能只使用 UserCoupon

`UserCoupon` 表示一张券当前是否可用、预留、锁定、使用或过期。它是券资源本身。

创建订单还需要一张订单级记录回答：

```text
这张订单是否尝试过使用某张券？
是否已经 Confirm/Cancel？
Cancel 是否先于 Try 到达？
这张券退款恢复后又被其他订单使用时，原订单历史是什么？
```

因此增加：

```text
t_order_coupon
```

## 13.2 t_order_coupon

```text
id
order_id                   UNIQUE NOT NULL
user_coupon_id             空回滚时可空
user_id                    可空
spu_id                     可空
discount_amount_snapshot   可空
resource_fingerprint       可空
status
cancel_reason
restore_refund_id          可空
version
create_time
update_time
```

建议状态：

```text
RESERVED
ORDER_CONFIRMED
USED
RELEASED
RESTORED
CREATION_CANCELLED
```

## 13.3 本地事务规则

Try：

```text
t_order_coupon 创建 RESERVED
+ user_coupon AVAILABLE -> RESERVING
```

Confirm：

```text
t_order_coupon RESERVED -> ORDER_CONFIRMED
+ user_coupon RESERVING -> LOCKED
```

创建 Cancel：

```text
t_order_coupon RESERVED -> CREATION_CANCELLED
+ user_coupon RESERVING -> AVAILABLE/EXPIRED
```

空回滚：

```text
只插入 t_order_coupon(orderId, CREATION_CANCELLED)
```

支付、订单取消、退款分别继续推进 `t_order_coupon` 和 `UserCoupon`，两者始终在同一本地事务中。

所有更新必须使用行锁或 `version` CAS。`use/release/restore` 必须校验实际关联的 `orderId`，不能仅凭 `userCouponId` 修改。

因为订单被限制在一个 SPU 内，一张 SPU 券可以作用于订单内多个 SKU 的汇总金额，不受多 SKU 影响。

---

## 14. Groupbuy 目标设计

## 14.1 三个对象各自负责什么

### t_group_order_reservation

一单一行，负责创建订单 TCC 分支和空回滚墓碑：

```text
id
order_id                  UNIQUE NOT NULL
activity_id               空回滚时可空
user_id                   可空
group_action              OPEN_TEAM / JOIN_TEAM，可空
target_team_id            参团目标，可空
team_id                   Try 成功后写入，可空
team_member_id            Try 成功后写入，可空
resource_fingerprint      可空
status                    TRIED / CONFIRMED / CANCELLED
cancel_reason
version
create_time
update_time
```

### t_group_team_member

表示订单对一个团队席位的真实占用关系：

```text
order_id                  UNIQUE
team_id
activity_id
user_id
role                      LEADER / MEMBER
status
version
```

`requestId` 可以保留作追踪字段，但不再承担内部幂等主键职责。

### t_group_team

表示多个订单共享的团队聚合。

团队业务边界由 `activityId` 决定。因为拼团活动属于 SPU，`GroupTeam.skuId` 不应继续作为建团、参团或成团的不变量。迁移期可以保留兼容字段，但新逻辑不得用它限制订单只能包含一个 SKU。

## 14.2 为什么 TeamMember 不能单独承担空回滚

普通幂等情况下，`TeamMember(orderId)` 足以证明一张订单占过一个团位。

但 Cancel 先于开团 Try 到达时：

- 团还不存在；
- `teamId` 不存在；
- 成员也不存在；
- 强行插入一个没有团队的“已取消成员”会污染业务语义。

因此使用轻量 `t_group_order_reservation` 保存墓碑，`TeamMember` 只表示真实成员关系。

## 14.3 开团 Try

Groupbuy 本地事务：

```text
创建 GroupOrderReservation(TRIED)
+ 创建 GroupTeam(WAIT_LEADER_ORDER)
+ 创建 TeamMember(PENDING_ORDER, role=LEADER, orderId)
```

`WAIT_LEADER_ORDER` 是临时团：

- 不进入公开 ZSet；
- 不允许参团；
- 不发布正式 TeamOpened 事件。

## 14.4 开团 Confirm

收到 `OrderCreationCommitted`：

```text
GroupOrderReservation: TRIED -> CONFIRMED
TeamMember: PENDING_ORDER -> WAIT_PAY
GroupTeam: WAIT_LEADER_ORDER -> FORMING
```

只有 Confirm 后才把团队加入公开读模型并发布正式团队事件。

## 14.5 开团 Cancel

创建订单失败时：

```text
GroupOrderReservation -> CANCELLED
TeamMember(PENDING_ORDER, LEADER) -> CANCELED
GroupTeam(WAIT_LEADER_ORDER) -> CANCELED
```

这是关闭一个从未正式成立的临时团，不是把它当作普通成团中的成员退位。

## 14.6 参团 Try

一个本地事务中：

```text
校验 GroupTeam 处于 FORMING
创建 GroupOrderReservation(TRIED)
CAS lockedCount + 1
创建 TeamMember(PENDING_ORDER, role=MEMBER, orderId)
```

## 14.7 参团 Confirm/Cancel

Confirm：

```text
GroupOrderReservation: TRIED -> CONFIRMED
TeamMember: PENDING_ORDER -> WAIT_PAY
```

Cancel：

```text
GroupOrderReservation: TRIED -> CANCELLED
TeamMember: PENDING_ORDER -> CANCELED
GroupTeam.lockedCount - 1
```

只有第一次成功执行 `TRIED -> CANCELLED` 的事务才能减一次 `lockedCount`。重复 Cancel 只能幂等返回。

## 14.8 多 SKU 为什么不影响 Groupbuy

Groupbuy 统计的是参与订单/用户数量，而不是订单明细数量：

```text
一个 orderId
→ 一个 GroupOrderReservation
→ 一个 TeamMember
→ 一个团位
```

订单内多个 SKU 由 OrderItem 和 InventoryItem 管理。Groupbuy 的 Try DTO 不需要传 SKU 列表，也不应该按 SKU 数量占多个团位。

---

## 15. MQ 与 Outbox 设计

## 15.1 两个创建决策事件

Order 只发布两个全局事实：

```text
order.event.topic : OrderCreationCommitted
order.event.topic : OrderCreationAborted
```

建议最小业务字段：

### OrderCreationCommitted

```text
orderId
orderType
userCouponId（可空，用于判断 Marketing 是否参与）
activityId（可空，用于判断 Groupbuy 是否参与和排查）
occurredAt
```

### OrderCreationAborted

```text
orderId
orderType
userCouponId（可空）
activityId（可空）
reasonCode
occurredAt
```

资源明细不需要放进 Confirm/Cancel 事件。参与者 Try 成功后已经保存了本地权威记录，后续只按 `orderId` 查本地资源。

## 15.2 订阅关系

| 事件 | consumer group | 行为 |
|---|---|---|
| OrderCreationCommitted | inventory 独立组 | 库存参与记录 Confirm |
| OrderCreationCommitted | marketing 独立组 | 选择券时 Confirm，否则跳过 |
| OrderCreationCommitted | groupbuy 独立组 | 拼团订单 Confirm，否则跳过 |
| OrderCreationAborted | inventory 独立组 | 释放或创建取消墓碑 |
| OrderCreationAborted | marketing 独立组 | 选择券时释放或建墓碑 |
| OrderCreationAborted | groupbuy 独立组 | 拼团订单取消或建墓碑 |

## 15.3 为什么用一个事件而不是三个同步 RPC

- Order 只表达一次全局事实，不聚合参与者响应。
- 三个消费者彼此独立，一个服务故障不阻塞其他服务。
- Outbox 保证 Order 本地决策与事件最终发送一致。
- RocketMQ 重投和参与者状态机共同保证最终执行。
- 订单创建响应不再被 Confirm 的技术延迟拖住。

## 15.4 messageId 与业务幂等

Outbox 继续携带 `messageId/schemaVersion/source/businessKey` 等消息头，用于追踪和必要时的 Inbox 去重。

本链路核心幂等不依赖 messageId，而依赖：

```text
orderId + 参与者本地状态机 + CAS/唯一键
```

同一业务事件即使因为 Outbox 或 RocketMQ 重发而拥有重复投递，也不能重复修改资源。

## 15.5 后续订单生命周期消息

创建 TCC Confirm 与支付后的资源变化不是同一件事：

- `OrderCreationCommitted`：订单存在，资源正式归属该订单。
- 支付成功：库存 locked -> sold、券 locked -> used、团成员 WAIT_PAY -> GROUPING。
- 未支付取消：释放库存、释放券、退出/关闭团位。
- 退款成功：退库存、恢复或补券、更新团成员。

多 SKU 后，Inventory 的支付/释放/退款命令仍可只携带 `orderId`，由本地库存明细决定具体 SKU 和数量。

Goods 的销量事件需要按订单明细表达，不能继续假设只有一个 `skuId/quantity`；可以发送 `items[]`，或按订单项发送多个幂等事件。该变化属于多 SKU 的后续消息契约调整，不改变创建 TCC。

---

## 16. 超时任务和故障恢复

## 16.1 Order 是全局决策主权方

Order 定时扫描：

```text
status = TRYING
AND lease_until < now
AND update_time 超过业务阈值
```

扫描任务使用 CAS：

```text
TRYING -> ABORTED
+ 同事务写 OrderCreationAborted Outbox
```

它解决：

- Order 在某个 Try RPC 前后崩溃；
- 客户端没有重试；
- 部分资源已经预占；
- 流程永远停在 TRYING。

执行租约用于避免后台任务把仍在正常执行 RPC 的前台请求误判为超时。前台只能在持有匹配 `ownerToken` 且流程仍为 `TRYING` 时作出 COMMITTED 决定。

如果后台已经 CAS 成功改成 `ABORTED`，迟到的前台不得再插入订单。

## 16.2 参与者本地任务是对账兜底，不是独立决策者

参与者可以扫描长期停留在临时状态的记录，但不能执行：

```text
预留超过 5 分钟 → 无条件释放
```

正确处理是通过只读 RPC 查询 Order 的全局决策：

| Order 决策 | 参与者动作 |
|---|---|
| `COMMITTED` | 补做 Confirm |
| `ABORTED` | 补做 Cancel |
| 活跃 `TRYING` | 等待 |
| Order 暂时不可用 | 保留资源，下次再查 |
| 找不到流程 | 作为异常幽灵数据处理并告警，不能与正常超时混为一谈 |

Order Outbox 是正常恢复路径，参与者扫描是 MQ 长期故障、消费者配置错误或历史脏数据下的第二道防线。

---

## 17. 关键失败场景推演

### 17.1 Try 前 Order 崩溃

- 流程表已有 `TRYING + orderId`；
- 没有资源被占用；
- 客户端重试可继续；
- 无重试时 Order 超时任务 ABORT，参与者建立无资源墓碑。

### 17.2 某个 Try 成功后 Order 崩溃

- 参与者保存 `orderId` 和 RESERVED/TRIED；
- 客户端重试取得同一 `orderId`，重复 Try 幂等返回；
- 无客户端重试时 Order 超时 ABORT；
- Cancel 事件释放已经存在的预占，并在未 Try 的参与者建立墓碑。

### 17.3 Try 成功但 RPC 响应丢失

- Order 可以按同一 `orderId` 重试 Try；
- 指纹一致则参与者返回第一次结果；
- Order 决定放弃时对所有适用参与者 Cancel，不依赖本地 checkpoint。

### 17.4 Cancel 先于 Try 到达

- 参与者插入 `orderId + CANCELLED` 墓碑；
- 迟到 Try 看到墓碑后拒绝；
- 解决空回滚和悬挂。

### 17.5 Order 创建事务提交后立即崩溃

- 订单已经存在；
- Process 已经 COMMITTED；
- Outbox 已经存在 Confirm 事件；
- 客户端重试直接返回同一订单；
- Dispatcher 后续继续发送 Confirm；
- 不允许改判 ABORTED。

### 17.6 部分参与者 Confirm 后 Order 或消费者崩溃

- Order 的 COMMITTED 决策不变；
- MQ 重投或参与者扫描继续 Confirm；
- 已 Confirm 的参与者幂等成功；
- 不存在“第三个 Confirm 失败导致整张订单失败”。

### 17.7 Confirm 与后续支付事件乱序

不同 Topic 或不同消费者之间不能假设严格顺序。支付事件如果先到，而参与者仍处于创建临时状态，应：

- 让消费失败并触发 MQ 重试；或
- 在本地状态机中先补齐可证明的创建 Confirm 再推进支付。

第一版推荐失败重试，语义更清晰。不能把支付事件静默 ACK 丢弃。

### 17.8 重复 Cancel、支付、退款事件

- 每个状态迁移使用前置状态和 CAS；
- 重复同一业务动作直接幂等返回；
- 非法逆向迁移拒绝并记录；
- 团队 `lockedCount/paidCount` 只能在成员状态首次成功迁移时修改一次。

---

## 18. 分层与代码职责

## 18.1 Order Application 层

负责：

- 创建订单用例编排；
- 流程表和执行租约；
- 调用 Goods 只读 ACL；
- 调用三个 Try ACL；
- 决定 COMMITTED 或 ABORTED；
- 调用本地事务组件写订单、流程状态和 Outbox；
- 根据 `orderType` 使用现有创建策略。

这是跨服务长流程，放在 Application 层符合现有项目规范。

## 18.2 Order Domain 层

负责：

- Order/OrderItem 聚合；
- 同一 SPU、多 SKU、数量和金额不变量；
- 订单状态机；
- 价格快照和订单生命周期规则。

Domain 层不负责 TCC 编排、RPC 顺序、Outbox 重试或流程租约。

## 18.3 参与者 Application 层

负责把 RPC/MQ 用例交给本服务领域逻辑，并控制本地事务。

## 18.4 参与者 Domain 层

负责本服务资源状态机和业务不变量：

- Inventory：总记录与多个库存明细；
- Marketing：订单用券记录与 UserCoupon；
- Groupbuy：订单拼团参与记录、TeamMember、GroupTeam。

---

## 19. 实施顺序

这次是四服务强关联更新，不能在生产语义下长期运行“新 Order + 旧参与者”或“旧 Order + 新参与者”的混合链路。

推荐分阶段编码、同版本联调：

### 阶段 1：冻结契约和状态机

- 确定新 Try RPC DTO；
- 确定 `OrderCreationCommitted/Aborted` MQ Schema；
- 确定四张核心新表/改造表；
- 确定状态迁移矩阵和错误码；
- 确定旧数据迁移策略。

### 阶段 2：先实现三个参与者的新协议

- 新增按 `orderId` 的 Try；
- 新增订单级参与记录和墓碑；
- 新增 Confirm/Cancel 消费者；
- 保证旧接口暂时可用，但新旧逻辑不能同时修改同一资源记录；
- 完成空回滚、悬挂、重复投递和并发测试。

### 阶段 3：重构 Order 数据模型

- Order + OrderItem；
- 多 SKU DTO、校验、计价和指纹；
- orderId 前置生成；
- 流程状态简化为 TRYING/COMMITTED/ABORTED；
- 保留普通/拼团订单策略模式。

### 阶段 4：切换 Order 编排

- 删除三次同步 bind；
- COMMIT/ABORT 决策与 Outbox 同事务；
- 新增超时 TRYING 扫描和执行租约；
- 订单创建成功后直接返回。

### 阶段 5：清理旧机制

- 删除 requestId 参与者主键依赖；
- 删除旧 bind RPC；
- 删除 `lastCompletedStep` 正向步骤机；
- 删除同步补偿编排；
- 删除会盲目释放资源的本地超时逻辑；
- 重命名 Saga 类、表、状态和注释。

---

## 20. 验收标准

### 20.1 标识与重试

- 同一 `requestId` 并发 100 次只产生一个 `orderId`。
- 同一 `requestId` 重试始终返回同一订单。
- 同一 `requestId` 更换任意核心参数都返回幂等冲突。
- `orderId` 在第一次 Try 之前已经存在并传给三个参与者。

### 20.2 多 SKU

- 一个订单可包含同一 SPU 下多个 SKU。
- 跨 SPU 请求被拒绝。
- 重复 SKU 自动合并或被明确拒绝，不能重复锁库存。
- Inventory 任意一个 SKU 不足时，整个批量 Try 不留下部分锁定。
- 拼团订单多 SKU 仍只生成一个 TeamMember、只占一个团位。

### 20.3 TCC

- Try/Confirm/Cancel 重复执行不会重复修改资源。
- Cancel 先到会建立墓碑。
- Cancel 后迟到 Try 被拒绝。
- Try 成功但响应丢失时，重试返回原结果。
- 参与者资源变化与状态记录处于同一本地事务。

### 20.4 Order 崩溃恢复

- 任意 Try 前后杀死 Order，客户端重试可以继续同一 `orderId`。
- 客户端不重试时，过期 TRYING 最终 ABORT 并释放资源。
- 前台执行租约与后台 ABORT 竞争时，只能有一个全局决定胜出。
- COMMITTED 后杀死 Order，订单仍成功且 Confirm 最终送达。

### 20.5 MQ

- Outbox 重发不会导致重复库存、重复用券或重复团队计数。
- 三个消费者任意一个暂停后恢复，能够继续完成 Confirm/Cancel。
- Confirm 与支付事件乱序时不丢业务动作。
- MQ 长期未送达时，参与者对账任务能依据 Order 决策补齐状态。

### 20.6 Groupbuy

- `WAIT_LEADER_ORDER` 临时团不可查询、不可参团。
- 开团创建失败会同时取消 leader member 和临时 team。
- 参团创建失败只释放该成员的一次团位。
- 重复取消不会重复减少 `lockedCount`。
- 团队按 activity/SPU 语义运行，不以单个 SKU 限制一张多 SKU 订单。

---

## 21. 最终定位

这套方案不是追求理论上的瞬时强一致，也不是依赖某个永不宕机的 TCC 中间件。

它使用项目已经具备的能力组成可靠链路：

```text
requestId 入口幂等
+ 稳定的服务端 orderId
+ Order 流程表保存全局决策
+ 同步 Try 获取资源竞争结果
+ 参与者订单级记录和状态机
+ Order 本地事务写订单与 Outbox
+ MQ 异步 Confirm/Cancel
+ Order 超时决策
+ 参与者本地对账兜底
```

最核心的思想可以概括为：

> **Order 负责决定这张订单最终存在还是不存在；资源服务负责保证自己的资源永远服从这个决定。**

Order 一旦提交订单，内部技术故障只能导致“资源状态暂时还没追上”，不能导致“已经创建的订单重新失败”；Order 一旦决定放弃，任何迟到 Try 都不能重新制造资源占用。

这就是本项目创建订单链路最终要达到的可靠性边界。
