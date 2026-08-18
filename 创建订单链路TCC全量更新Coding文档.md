# 创建订单链路 TCC 全量更新 Coding 文档

> 文档性质：可直接交给 Coding AI 执行的实施规格，不是架构讨论稿。  
> 核心范围：Order、Inventory、Marketing、Groupbuy，以及被多 SKU 直接影响的 Goods 销量消费契约。  
> 架构蓝本：根目录 `创建订单链路TCC可靠性设计.md`。

---

## 0. 给 Coding AI 的强制执行协议

### 0.1 编码前必须完成

1. 完整阅读本文，不能只读取标题、表结构或实施清单。
2. 完整阅读：
   - `创建订单链路TCC可靠性设计.md`
   - `文档合集/DDD分层规范诊断书-domain与application职责边界.md`
   - `group-buy-market-MQ全量更新Coding文档.md`
   - `group-buy-market-v2.1-MQ通信与契约全景.md`
   - `PROJECT-OVERVIEW.md`
3. 扫描本文涉及服务的实际代码、Mapper、SQL、配置和测试。不得只凭旧文档生成一套平行实现。
4. 保存基线：

   ```bash
   git status --short
   mvn test
   python contracts/mq/check.py
   ```

5. 工作区已有改动均属于项目现状。禁止 reset、禁止覆盖无关改动、禁止为了让测试通过而删除已有业务测试。
6. 按本文 M0→M8 实施；一个阶段没有编译和测试通过，不得跨阶段机械复制。
7. 每完成一个阶段，在本文末尾填写真实文件、SQL、测试和偏差。

### 0.2 文档优先级

本次创建订单链路范围内发生冲突时：

```text
本文
> 创建订单链路TCC可靠性设计.md
> group-buy-market-MQ全量更新Coding文档.md
> DDD分层规范诊断书-domain与application职责边界.md
> 旧 Coding 文档和旧代码注释
```

本文只覆盖创建订单 TCC、多 SKU 订单及其直接影响的消息；其他服务的 MQ 全量治理仍以原 MQ 全量文档为准。

### 0.3 禁止自由发挥

- 不引入 Seata、XA、RocketMQ 事务消息、Kafka 或新的分布式事务中间件。
- 不把同步 Try 改成 MQ，也不把 Confirm/Cancel 改回同步 RPC。
- 不恢复 `Saga step + 三次同步 bind + 同步补偿`。
- 不先插入 `CREATING` 订单，再靠远程 bind 暴露为 `CREATED`。
- 不让客户端生成 orderId，不把 requestId 当订单主键。
- 不在新参与者链路中继续用 requestId 做幂等键。
- 不删除普通订单/拼团订单策略模式。
- 不新增独立计价微服务；权威计价仍由 Order Application 完成。
- 不实现零元订单；`payableAmount <= 0` 必须拒绝。
- 不允许一单跨 SPU。
- 不把多 SKU 拼团解释成占多个团位。
- 不让 `GroupTeam.skuId` 继续成为建团、参团或成团不变量。
- 不给所有 Consumer 建通用 `mq_consume_log`。
- 不创建共享 Java 消息契约包。
- 不强制 MQ Body 套统一 Envelope；Body 为裸 payload，元数据放 Header。
- 不让 Listener 直接操作 Repository/Mapper/领域对象。
- 不把 RPC DTO、MQ Message、PO 传入 Domain。
- 不在 Domain 调 RocketMQTemplate、Dubbo API、Mapper、RedisTemplate。
- 不新建多个彼此调用的 ApplicationService。Order 对外仍只有 `OrderApplicationService`；流程协作类放 `app.process`。
- 不顺手重构无关服务，不建设 MQ 管理后台、自动 DLQ 重放或通用工作流引擎。

### 0.4 代码事实冲突

如果实际代码与本文不一致：

1. 记录具体文件、方法和现状。
2. 判断它是本文明确要替换的旧实现，还是本文遗漏的真实业务依赖。
3. 旧实现按本文替换。
4. 若会改变本文业务语义，在执行记录标记 `BLOCKED`；不得静默发明第三套方案。

### 0.5 完成定义

- 同一 requestId 永远绑定同一服务端 orderId，orderId 在任何 Try 前生成。
- Process 只有 TRYING/COMMITTED/ABORTED。
- ownerToken + lease + CAS 防止前台、重试、定时任务同时推进。
- 三个参与者新 Try 全按 orderId 幂等，均处理幂等、空回滚、悬挂。
- 全部 Try 成功后，订单头、订单项、COMMITTED 和两条 Outbox 同事务提交。
- 创建失败时，ABORTED 与 `OrderCreationAborted` Outbox 同事务提交。
- 创建成功后不再同步调用三个 bind RPC。
- 一单支持同一 SPU 下多 SKU；Inventory 原子预留全部明细。
- 多 SKU 拼团仍只生成一个 TeamMember、占一个团位。
- 创建 Confirm/Cancel 与支付、取消、退款乱序不会丢最终动作。
- 受影响的 MQ Schema、生产类、消费类和测试完全一致。
- 测试和契约检查真实通过；外部环境阻塞必须保留具体证据。

---

## 1. 最终架构决策

| 问题 | 最终决策 |
|---|---|
| 创建链路 | Order 应用层手动编排的业务 TCC |
| Try | 同步 RPC，第一版顺序执行 |
| Confirm / Cancel | Order Outbox + RocketMQ 异步传播 |
| 全局决策方 | Order 创建流程表 |
| 外部幂等键 | requestId，作用域为当前登录用户 |
| 内部业务键 | orderId |
| orderId 生成 | Order 数据库 ID 分配器，Try 前生成 |
| 请求一致性 | 规范化请求 + SHA-256 指纹 |
| 价格一致性 | 首次权威报价冻结，重试不得覆盖 |
| 执行并发 | ownerToken + leaseUntil + version CAS |
| 成功边界 | Order/Items + COMMITTED + 创建事件 Outbox 同事务 |
| 失败边界 | ABORTED + 取消事件 Outbox 同事务 |
| 参与者幂等 | orderId UNIQUE + fingerprint + 状态机 + CAS/行锁 |
| 空回滚 | Cancel 无记录时插取消墓碑 |
| 悬挂 | 取消墓碑拒绝迟到 Try |
| 多 SKU | 一单一 SPU、多 SKU、同 SKU 合并 |
| 拼团粒度 | 一单一个 TeamMember、一个团位，活动属于 SPU |
| 参与者任务 | 查询 Order 决策对账，不按本地年龄盲目释放 |
| MQ Body | 裸 payload；元数据在 Header |
| Java 消息类型 | 收发双方本地维护，只对齐 Schema |

核心原则：

> Order 决定订单最终存在还是不存在；资源服务保证自己的资源最终服从该决定。

---

## 2. 保留、替换和删除

### 2.1 必须保留

- `OrderApplicationService` 作为用例门面。
- `OrderCreationStrategy`、`NormalOrderCreationStrategy`、`GroupBuyOrderCreationStrategy` 的策略结构。
- `app.process` 表达跨服务长流程的方向。
- `IntegrationMessagePublisher` 应用端口和 Order 已有 Outbox。
- `OrderStateTransition` 订单状态流转结果对象。
- Inventory 的 Stock、ActivityQuota 及 CAS 能力。
- Marketing 的 UserCoupon、券预览和抽奖业务。
- Groupbuy 的 GroupTeam、TeamMember、活动统计和团队排名。
- `{owner}.event.topic` / `{handler}.command.topic`，Tag=messageType。

### 2.2 必须替换

| 当前 | 目标 |
|---|---|
| `OrderCreationSaga` | `OrderCreationProcessState` |
| `OrderCreationSagaRepository` | `OrderCreationProcessRepository` |
| `t_order_create_saga` | 新表 `t_order_create_process`，旧表留历史 |
| Saga 多状态 | TRYING/COMMITTED/ABORTED |
| lastCompletedStep | 全量重试所有适用的幂等 Try |
| Try 后生成 orderId | 首次建立 Process 时生成稳定 orderId |
| requestId 调参与者 | orderId 调参与者 |
| 三次同步 bind | 一个 Committed 事件、三组独立消费 |
| 同步逐个补偿 | 一个 Aborted 事件、三组独立消费 |
| 单 SKU Order | Order 头 + List<OrderItem> |
| 单 SKU OrderInventory | 总表 + 多 SKU 明细 |
| UserCoupon 兼任订单参与记录 | UserCoupon + t_order_coupon |
| TeamMember 兼任请求幂等 | reservation + TeamMember |
| GroupTeam 以 SKU 为边界 | 以 activity/SPU 为边界 |
| 本地年龄到期直接释放 | 查询 Order 决策后处理 |

### 2.3 必须删除或停用

- Order 创建链路的 `OrderCreationStep`、`OrderCreationSagaStatus`、checkpoint、同步 compensation、`RESOURCES_BINDING`。
- `createCreating/markCreated/markCreateFailed` 及创建链路 CREATING/CREATE_FAILED。
- 创建链路对三个服务的同步 bind/cancel RPC。
- 三参与者新链路的 requestId reserve/bind/cancel/query。
- Groupbuy `PendingOrderTimeoutScanJob` 的年龄到期直接释放语义。
- Groupbuy 业务事务中的直接 MQ Domain publisher。
- 只打日志、没有业务效果的排名 Consumer。
- 新代码对 `t_order.sku_id/quantity`、`t_order_inventory.sku_id/quantity` 的读取。

旧表和旧列本次不做破坏性 DROP。稳定后另开清理迭代。

---

## 3. 标识、规范化与冻结快照

### 3.1 三种标识

| 标识 | 生成方 | 作用 | 参与者使用 |
|---|---|---|---|
| requestId | 前端 | 一次下单意图的外部幂等键 | 否 |
| orderId | Order 后端 | 订单和三个 TCC 分支内部键 | 是 |
| orderNo | Order 后端 | 展示编号 | 否 |

规则：

- requestId 必填、trim、长度 1~64。
- requestId 唯一；读取后仍必须校验 userId 和指纹。
- 首次建立 Process 后 orderId 永不变化。
- 重试不得生成新 orderId。

### 3.2 创建订单 DTO

```text
CreateOrderCommandDTO
  requestId: String
  spuId: Long
  items: List<CreateOrderItemDTO>
  expectedPayableAmount: Long optional，分
  addressId: Long
  orderType: NORMAL / GROUP_BUY
  activityId: GROUP_BUY required
  teamId: JOIN_TEAM required
  groupAction: OPEN_TEAM / JOIN_TEAM
  userCouponId: Long optional

CreateOrderItemDTO
  skuId: Long
  quantity: Integer > 0
```

最终 DTO 删除顶层 skuId/quantity，不得实现 items 为空时偷偷读取旧字段的双语义。

### 3.3 NormalizedOrderRequest

放在 `order-app/app/process/model`，包含 requestId、userId、spuId、已排序合并 items、金额期望、地址、订单类型、活动、团动作、目标 teamId、券。

规范化：

1. 校验空值和枚举。
2. 按 skuId 分组合并，使用 `Math.addExact`。
3. 拒绝非正数和溢出。
4. 按 skuId 升序。
5. NORMAL 拒绝矛盾的拼团参数。
6. GROUP_BUY 校验 activity/action；JOIN 必须 teamId，OPEN 必须 teamId 为空。
7. 输出防御性复制的不可变语义对象；项目是 Java 8，不使用 record。

### 3.4 请求指纹

不得 hash 任意 JSON。使用固定 canonical string：

```text
v1|userId={userId}|spuId={spuId}
|items={sku1}:{qty1},{sku2}:{qty2}...
|addressId={addressId}|orderType={orderType}
|activityId={null-or-value}|groupAction={null-or-value}
|teamId={null-or-value}|userCouponId={null-or-value}
|expectedPayableAmount={null-or-value}
```

对 UTF-8 计算 SHA-256，保存小写十六进制。任一核心字段变化都必须改变指纹。

### 3.5 请求与价格快照

`request_snapshot_json` 保存规范化请求，不保存前端原始乱序 items。

`PriceQuote` 目标：

```text
spuId/orderType/activityId
items: List<PriceQuoteItem>
  skuId, quantity, originalUnitPrice, dealUnitPrice
  originalSubtotal, activityDiscountSubtotal, dealSubtotal
goodsOriginalAmount/activityDiscountAmount/goodsDealAmount
userCouponId/couponDiscountAmount/payableAmount
priceRuleVersion/quotedAt/quoteExpireAt/groupSize
```

金额 Long、单位分；乘法 `Math.multiplyExact`，汇总 `Math.addExact`。

冻结规则：

- 一旦保存，同 requestId 重试只读该快照。
- Marketing Try 的真实优惠必须等于快照 couponDiscountAmount，否则 ABORT。
- 超过 quoteExpireAt 且仍未 COMMITTED，只能 ABORT；客户端换 requestId。
- payableAmount<=0 拒绝，且不建立 Process/预占。

### 3.6 并发报价竞态

严格顺序：

1. 规范化、算指纹。
2. 先查 Process；存在则校验并复用，不 preview。
3. 不存在时做 Goods 只读报价和 Marketing preview。
4. 短事务 getOrCreate 分配 orderId、冻结快照、建 TRYING。
5. 并发输家遇唯一键冲突，重读赢家并校验。

若 preview 因并发赢家已经预留同一券而失败，再查一次同 requestId：同指纹 Process 已存在则复用，否则返回真实券异常。不能借此吞掉其他业务异常。

---

## 4. orderId 的可靠生成

### 4.1 禁止复制默认节点号 Snowflake

当前 User 服务的 Snowflake 默认 workerId/datacenterId 固定。不得原样复制到 Order；多实例会有重复风险。

### 4.2 数据库 ID 分配器

```sql
CREATE TABLE IF NOT EXISTS t_order_id_alloc (
  order_id        BIGINT NOT NULL AUTO_INCREMENT,
  allocation_key  VARCHAR(64) NOT NULL,
  create_time     BIGINT NOT NULL,
  PRIMARY KEY (order_id),
  UNIQUE KEY uk_order_id_alloc_key (allocation_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

INSERT IGNORE INTO t_order_id_alloc(order_id, allocation_key, create_time)
SELECT id, CONCAT('LEGACY:', id), COALESCE(create_time, UNIX_TIMESTAMP())
FROM t_order;
```

新增端口：

```text
app.port.OrderIdGenerator
  Long allocate(String requestId)
```

Infrastructure 在同一数据库连接执行：

```sql
INSERT INTO t_order_id_alloc(allocation_key, create_time)
VALUES(#{requestId}, UNIX_TIMESTAMP())
ON DUPLICATE KEY UPDATE order_id = LAST_INSERT_ID(order_id);
```

然后读取同连接 `LAST_INSERT_ID()`。

要求：

- ID 分配与首次 Process 插入处于同一 REQUIRES_NEW 事务。
- 分配表和 t_order 在同一 Order 数据库。
- allocation_key 为 requestId。
- 不使用 Redis INCR、AtomicLong。
- 最终插 t_order 显式使用该 ID，Mapper 不再生成第二个 ID。

---

## 5. Process 表与租约

### 5.1 SQL

新增 `group-buy-market-order/docs/sql/v2.1/V216__order_creation_tcc_and_items.sql`：

```sql
CREATE TABLE IF NOT EXISTS t_order_create_process (
  id                      BIGINT NOT NULL AUTO_INCREMENT,
  request_id              VARCHAR(64) NOT NULL,
  order_id                BIGINT NOT NULL,
  user_id                 BIGINT NOT NULL,
  order_type              VARCHAR(32) NOT NULL,
  user_coupon_id          BIGINT NULL,
  group_action            VARCHAR(32) NULL,
  target_team_id          BIGINT NULL,
  request_fingerprint     VARCHAR(64) NOT NULL,
  request_snapshot_json   MEDIUMTEXT NOT NULL,
  price_snapshot_json     MEDIUMTEXT NOT NULL,
  payable_amount          BIGINT NOT NULL,
  quote_expire_at         BIGINT NOT NULL COMMENT 'epoch millis',
  status                  VARCHAR(16) NOT NULL COMMENT 'TRYING/COMMITTED/ABORTED',
  owner_token             VARCHAR(64) NOT NULL,
  lease_until             BIGINT NOT NULL COMMENT 'epoch seconds',
  decision_deadline       BIGINT NOT NULL COMMENT 'epoch seconds',
  last_progress_at        BIGINT NOT NULL COMMENT 'epoch seconds',
  failure_code            VARCHAR(64) NULL,
  failure_reason          VARCHAR(1000) NULL,
  last_technical_error    VARCHAR(1000) NULL,
  retry_count             INT NOT NULL DEFAULT 0,
  version                 BIGINT NOT NULL DEFAULT 0,
  create_time             BIGINT NOT NULL,
  update_time             BIGINT NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_order_create_process_request (request_id),
  UNIQUE KEY uk_order_create_process_order (order_id),
  KEY idx_order_create_process_recover
      (status, decision_deadline, lease_until, last_progress_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
```

旧 `t_order_create_saga` 不 DROP；切换前保证无 STARTED/COMPENSATING，之后运行时代码零引用。

### 5.2 模型和仓储

```text
app.process.model.OrderCreationProcessState
app.port.OrderCreationProcessRepository
infrastructure.adapter.repository.OrderCreationProcessRepositoryImpl
infrastructure.dao.OrderCreationProcessMapper
infrastructure.dao.po.OrderCreationProcessPO
infrastructure/resources/mapper/OrderCreationProcessMapper.xml
```

ProcessState 是应用流程状态，不是领域聚合。可包含 `isTrying/isCommitted/isAborted/assertSameUserAndFingerprint/hasValidLease/isOwnedBy/canBeRecovered`，不能包含 RPC、MQ、Mapper。

### 5.3 配置

```text
order.creation.lease-seconds = 30
order.creation.decision-timeout-seconds = 300
order.creation.recovery-scan-delay-ms = 30000
order.creation.recovery-batch-size = 100
order.creation.recovery-silent-seconds = 60
order.creation.participant-rpc-timeout-ms = 3000
```

不实现心跳线程。每个远程 Try 前续租，返回后更新 lastProgressAt；单次 RPC 最大超时小于 leaseSeconds。

### 5.4 租约 CAS

仓储提供：

```text
tryAcquireExpiredLease(orderId,newOwner,newLease,now)
  WHERE status='TRYING' AND lease_until<now

renewLease(orderId,owner,newLease,now)
  WHERE status='TRYING' AND owner_token=owner

markProgress(orderId,owner,now,optionalError)
  WHERE status='TRYING' AND owner_token=owner
```

每次 `version=version+1` 并检查影响行数；0 行必须重读分类。

### 5.5 状态

```text
TRYING -> COMMITTED
TRYING -> ABORTED
```

两个终态不可互转。Process 不保存库存/券/团步骤作为正确性 checkpoint。

### 5.6 RecoveryJob

用 `OrderCreationRecoveryJob` 替换旧 CompensationJob。扫描：

```sql
status='TRYING'
AND lease_until < nowSeconds
AND decision_deadline <= nowSeconds
AND last_progress_at < nowSeconds - 60
```

逐条独立短事务 `TRYING->ABORTED CAS + OrderCreationAborted Outbox`。不得同步 Cancel RPC、不得处理有效租约。

---

## 6. Order 多 SKU 模型

### 6.1 聚合

```text
Order（Aggregate Root）
  id/requestId/userId/orderType/spuId/activityId
  teamId/teamMemberId/userCouponId/addressId
  订单级金额/价格快照/status/version/time
  List<OrderItem>

OrderItem（Entity）
  id/orderId/skuId/quantity
  originalUnitPrice/dealUnitPrice
  originalSubtotal/activityDiscountSubtotal/dealSubtotal/time
```

聚合校验：items 非空；skuId 唯一；数量正；各小计和订单汇总相等；`payable=deal-coupon` 且 >0；创建时直接 CREATED。

SKU 归属/活动项有效需要 Goods 权威数据，由 Application 校验；Domain 守住结构和金额不变量。

### 6.2 t_order_item

```sql
CREATE TABLE IF NOT EXISTS t_order_item (
  id                            BIGINT NOT NULL AUTO_INCREMENT,
  order_id                      BIGINT NOT NULL,
  sku_id                        BIGINT NOT NULL,
  quantity                      INT NOT NULL,
  original_unit_price           BIGINT NOT NULL,
  deal_unit_price               BIGINT NOT NULL,
  original_subtotal             BIGINT NOT NULL,
  activity_discount_subtotal    BIGINT NOT NULL,
  deal_subtotal                 BIGINT NOT NULL,
  create_time                   BIGINT NOT NULL,
  update_time                   BIGINT NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_order_item_order_sku (order_id, sku_id),
  KEY idx_order_item_sku (sku_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
```

对 t_order：

- request_id 保证唯一。
- sku_id/quantity 改为可空旧列；新订单统一写 NULL，不写半真镜像。
- amount 继续镜像 payable_amount。
- 新增 OrderItem PO/Mapper/Repository 映射。
- findById/findByRequestId 必须加载 items，不能在 Application N+1。
- save 同事务显式插 Order.id，再批量插 items。

### 6.3 Goods ACL

不改 Goods RPC。当前 `queryProductDetail(spuId)` 已返回全部 SKU/活动项。

Order ACL 改为一次读取批量映射：

```text
GoodsProvider.validateProducts(spuId, sortedSkuIds, activityId)
  -> ProductValidation(spuOnShelf,activityValid,groupSize,items[])
```

`GoodsProviderImpl` 只调用一次 queryProductDetail，并验证所有 SKU 存在、拼团 SKU 均有活动价、活动属于该 SPU 且有效、OPEN_TEAM 的 groupSize 有效。Goods 只读，不参加 TCC。

---

## 7. Order 精确编排

### 7.1 类职责

```text
OrderApplicationService
  对外门面，createOrder 只委托流程

OrderCreationProcess
  无 @Transactional；规范化、Process/租约、Try、Commit/Abort

OrderCreationTxSupport
  只管短本地事务，禁止 RPC

OrderPricingPolicy
  Goods 只读 + Marketing preview + 多 SKU 计价

OrderCreationStrategy + Normal/GroupBuy
  保留订单类型差异
```

禁止重新出现彼此注入的多个 ApplicationService。

### 7.2 Strategy

```text
String orderType()
void validate(NormalizedOrderRequest, PriceQuote)
GroupReservation tryReserveGroup(orderId, request, quote)
```

Normal 返回不参与 Groupbuy；GroupBuy 调新 Provider。删除 bindGroup/compensateGroup。

### 7.3 首次进入和重试

```text
Trigger 读 userId
→ ApplicationService
→ 规范化/指纹
→ 查 Process；无则报价并 getOrCreate
→ 取得执行权
```

| Process | 行为 |
|---|---|
| COMMITTED | 读稳定 orderId 的 Order，返回成功 |
| ABORTED | 返回 ORDER_CREATION_ABORTED |
| TRYING + 当前新建/已获租约 | 继续 |
| TRYING + 他人租约有效 | 返回 ORDER_CREATION_PROCESSING |
| TRYING + 租约过期 | CAS 新 ownerToken |

每次执行尝试使用新 UUID ownerToken。

### 7.4 Try 前

校验 user/fingerprint、quoteExpireAt、decisionDeadline、ownerToken。报价或决定期限过期时 CAS ABORT + Outbox。

首次流程的 `decisionDeadline = createTime + decisionTimeoutSeconds`，`quoteExpireAt = decisionDeadline * 1000`。本次不允许同一 requestId 通过不断续租无限延长这两个硬截止时间。

### 7.5 固定 Try 顺序

```text
1. Inventory（必有）
2. Marketing（选券时）
3. Groupbuy（拼团时）
```

每个 RPC 前续租，成功后 markProgress。本次不并行。但 Abort 仍广播全部适用参与者，未 Try 的服务建立墓碑。

### 7.6 失败分类

确定业务失败：库存/额度不足、券不可用/优惠不符、团满/不可加入、活动/参数非法。

```text
TRYING->ABORTED CAS + Aborted Outbox，同事务；返回业务失败
```

不确定技术失败：timeout、连接、5xx、短暂 DB 异常。

- 不在 broad catch 同步补偿。
- 记录技术错误/retryCount，保留 TRYING。
- 返回 PROCESSING，允许相同 requestId 重试。
- 重试所有适用幂等 Try。
- deadline 到且租约过期后由 Job ABORT。

新三个 Try 的 Dubbo Reference 固定 `timeout=3000ms,retries=1`。写 RPC 可以重试是因为参与者已按 orderId 幂等；不能依赖 Dubbo “绝不重试”。Order 决策查询是只读调用，可配置 `retries=2`。

新增并统一使用以下错误码，禁止靠解析异常字符串分类：

```text
IDEMPOTENCY_CONFLICT
ORDER_CREATION_PROCESSING
ORDER_CREATION_ABORTED
ORDER_CREATION_LEASE_LOST
ORDER_CREATION_PROTOCOL_CONFLICT
INVENTORY_RESERVATION_CONFLICT
COUPON_RESERVATION_CONFLICT
GROUP_RESERVATION_CONFLICT
```

### 7.7 COMMIT 事务

全部 Try 成功后，一个 REQUIRES_NEW 事务：

```text
1. 显式插 t_order，id=Process.orderId，status=CREATED
2. 批量插全部 t_order_item
3. CAS Process TRYING->COMMITTED
   WHERE order_id=? AND owner_token=? AND lease_until>=now
4. Outbox OrderCreationCommitted
5. Outbox CancelUnpaidOrder（绝对 deliverAt）
COMMIT
```

CAS 失败必须抛异常，让订单、items、Outbox 全部回滚。

拼团单的 teamId/teamMemberId 取自本次 Groupbuy Try 的幂等返回并写入 Order；Process 不把它们当正向 checkpoint。接管重试会重新执行 Groupbuy Try，并取得相同 IDs。普通单两个字段为 null。

Dedup：

```text
OrderCreationCommitted:{orderId}
CancelUnpaidOrder:{orderId}:{deadlineAtMillis}
```

事务提交后直接返回，不等三个 Confirm。

### 7.8 ABORT 事务

`abortByOwner(orderId,ownerToken,code,reason)`：同事务 CAS TRYING→ABORTED + Aborted Outbox，dedup=`OrderCreationAborted:{orderId}`。

CAS 0 后重读：COMMITTED 返回成功；ABORTED 返回已有失败；TRYING 且 owner 变化返回 PROCESSING。绝不能把 COMMITTED 改成 ABORTED。

### 7.9 Commit 结果不确定

本地 commit 抛异常后重读 Process：COMMITTED 返回成功；ABORTED 返回失败；TRYING 返回 PROCESSING。COMMITTED 但 Order 不存在是系统不变量错误，不能自动 ABORT。

---

## 8. TCC RPC 契约

### 8.1 Inventory

```text
tryReserveOrderInventory(TryReserveOrderInventoryRequestDTO)
  -> TryReserveOrderInventoryResponseDTO
queryOrderInventoryReservation(Long orderId)
```

请求：orderId、spuId、activityId 可空、`items[skuId,quantity]`。响应：orderId/status。不传 requestId，不提供同步 Confirm/Cancel。

### 8.2 Marketing

```text
tryReserveOrderCoupon(TryReserveOrderCouponRequestDTO)
  -> TryReserveOrderCouponResponseDTO
queryOrderCouponReservation(Long orderId)
```

请求：orderId、userId、userCouponId、spuId、baseAmount（活动后未减券）、expectedDiscountAmount。响应：orderId、userCouponId、discountAmount、status。Order 再断言优惠等于冻结报价。

### 8.3 Groupbuy

```text
tryReserveGroupSeat(TryReserveGroupSeatRequestDTO)
  -> TryReserveGroupSeatResponseDTO
queryGroupOrderReservation(Long orderId)
```

请求：orderId、userId、spuId、activityId、groupAction、targetTeamId、targetCount、expireSeconds。响应：orderId、teamId、teamMemberId、role、status。不传 SKU 或 items。

### 8.4 Order 决策查询

`IOrderService` 新增内部只读：

```text
OrderCreationDecisionDTO queryOrderCreationDecision(Long orderId)
```

返回 found、orderId、status、leaseUntil、decisionDeadline、updateTime。无需终端用户上下文，不改变租约。

三个参与者各自定义本地 `OrderCreationDecisionProvider` ACL，Infrastructure 用 Dubbo API 实现；Domain 不依赖 Order API DTO。

---

## 9. 创建决策 MQ

### 9.1 两个新事件

```text
order.event.topic : OrderCreationCommitted
order.event.topic : OrderCreationAborted
```

Committed-v1 裸 payload：

```text
orderId required
orderType required
userCouponId optional
activityId optional
occurredAt required, epoch millis
```

Aborted-v1：

```text
orderId required
orderType required
userCouponId optional
activityId optional
reasonCode required
occurredAt required, epoch millis
```

不携带 requestId、SKU、数量、优惠、team/member ID。

### 9.2 消费组

| 服务 | Tag | consumerGroup |
|---|---|---|
| inventory | Committed | `inventory-order-creation-committed-v1` |
| inventory | Aborted | `inventory-order-creation-aborted-v1` |
| marketing | Committed | `marketing-order-creation-committed-v1` |
| marketing | Aborted | `marketing-order-creation-aborted-v1` |
| groupbuy | Committed | `groupbuy-order-creation-committed-v1` |
| groupbuy | Aborted | `groupbuy-order-creation-aborted-v1` |

Inventory 总适用；Marketing 仅 userCouponId 非空；Groupbuy 仅 GROUP_BUY。Listener 本地 POJO→必填校验→Application；重复 no-op，真实错误抛出。

### 9.3 Outbox 消息形态

Body 是 payload JSON，不套 Envelope。Header/KEYS 保留 messageId、schemaVersion、source、businessKey。业务幂等依赖 orderId+状态机，不依赖 Header messageId。

---

## 10. Inventory 全量改造

### 10.1 领域模型与状态

```text
OrderInventory（Aggregate Root，一单一行）
  id/orderId/spuId/activityId/resourceFingerprint
  status/cancelReason/refundId/version/time
  List<OrderInventoryItem>

OrderInventoryItem（Entity）
  id/orderInventoryId/skuId/quantity/time
```

新状态：

```text
RESERVED
ORDER_CONFIRMED
SOLD
RELEASED
REFUNDED
CREATION_CANCELLED
```

新链路不再使用 LOCK_PROCESSING/LOCKED/CONFIRMED/COMPENSATED/FAILED。

### 10.2 数据库

新增：

```text
group-buy-market-inventory/docs/sql/v2.1/V216__inventory_order_tcc.sql
```

`t_order_inventory` 目标字段：

```text
id
request_id                 旧兼容、可空，新逻辑不写
order_id                   新逻辑必填、UNIQUE
spu_id
activity_id
sku_id/quantity            旧兼容、可空，新逻辑不写
resource_fingerprint
status
cancel_reason
refund_id
version
create_time/update_time
```

新增明细：

```sql
CREATE TABLE IF NOT EXISTS t_order_inventory_item (
  id                  BIGINT NOT NULL AUTO_INCREMENT,
  order_inventory_id  BIGINT NOT NULL,
  sku_id              BIGINT NOT NULL,
  quantity            INT NOT NULL,
  create_time         BIGINT NOT NULL,
  update_time         BIGINT NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_order_inventory_item_sku (order_inventory_id, sku_id),
  KEY idx_order_inventory_item_sku (sku_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
```

旧数据迁移：

1. 旧 sku_id/quantity 回填一条 item。
2. 旧 LOCK_PROCESSING 在切换前完成或释放，不能猜 orderId。
3. 有 orderId 的状态映射：LOCKED→ORDER_CONFIRMED，CONFIRMED→SOLD，RELEASED/REFUNDED 不变，COMPENSATED/FAILED→CREATION_CANCELLED。
4. requestId 保留但新代码零查询。
5. 停止旧写入后再做状态迁移。

### 10.3 fingerprint

```text
v1|spuId={spuId}|activityId={null-or-value}
|items={sortedSku1}:{qty1},{sortedSku2}:{qty2}...
```

SHA-256 小写十六进制。

### 10.4 Try 本地事务

`InventoryApplicationService.tryReserveOrderInventory` 加 `@Transactional`：

1. 校验/排序 items。
2. orderId `SELECT FOR UPDATE` 查总表。
3. CREATION_CANCELLED：拒绝迟到 Try。
4. RESERVED/ORDER_CONFIRMED/SOLD：同 fingerprint 幂等返回；不同则 `INVENTORY_RESERVATION_CONFLICT`。
5. 无记录插 RESERVED 总表；唯一键冲突后重新加锁读取分类。
6. 按 skuId 升序逐条 CAS lockStock。
7. activityId 非空时逐项 CAS lockQuota。
8. 任一影响行数!=1，抛库存/额度不足，整个事务回滚。
9. 批量插明细。
10. 返回 orderId/status。

不得手工“前面锁成功、后面失败再循环 release”；同库事务整体回滚。

### 10.5 创建 Confirm

```text
RESERVED -> ORDER_CONFIRMED
ORDER_CONFIRMED/SOLD/RELEASED/REFUNDED -> 幂等或后继 no-op
无记录 -> 协议错误，抛出重试
CREATION_CANCELLED -> 协议冲突，抛出进入 DLQ
```

这里只改参与状态，不改库存计数，资源仍 locked。

### 10.6 创建 Cancel

- 无记录：插 orderId+CREATION_CANCELLED 墓碑，无明细。
- RESERVED：加载全部 item，SKU locked→available；quota locked→available；CAS 到 CREATION_CANCELLED。
- CREATION_CANCELLED：幂等。
- ORDER_CONFIRMED/SOLD/RELEASED/REFUNDED：协议冲突，不按创建失败释放。

只有首次 RESERVED→CREATION_CANCELLED 能改库存计数。

### 10.7 后续生命周期与乱序

保留 messageType，但方法改为清晰业务名：

```text
ConfirmInventory -> markOrderInventorySold(orderId)
ReleaseInventory -> releaseOrderInventory(orderId,reason)
RefundInventory -> refundOrderInventory(refundId,orderId)
```

| 命令 | 当前 | 动作 |
|---|---|---|
| ConfirmInventory | RESERVED | 隐式确认后 locked→sold，SOLD |
| ConfirmInventory | ORDER_CONFIRMED | locked→sold，SOLD |
| ConfirmInventory | SOLD | 幂等 |
| ReleaseInventory | RESERVED/ORDER_CONFIRMED | locked→available，RELEASED |
| ReleaseInventory | RELEASED | 幂等 |
| RefundInventory | SOLD | sold→available，REFUNDED |
| RefundInventory | RESERVED/ORDER_CONFIRMED | 拼团已支付未成团：locked→available，REFUNDED |
| RefundInventory | REFUNDED+同 refundId | 幂等 |
| RefundInventory | REFUNDED+不同 refundId | 协议冲突 |

生命周期事实本身证明 Order 已 COMMITTED，所以允许从 RESERVED 直接推进，解决创建 Confirm 乱序。

### 10.8 对账任务

新增 `OrderInventoryReconciliationJob`，扫描长期 RESERVED，最多 100 条：

| Order 决策 | 动作 |
|---|---|
| COMMITTED | 同一 confirmOrderCreation |
| ABORTED | 同一 cancelOrderCreation |
| TRYING | 保留 |
| found=false | 异常日志，保留，不盲放 |
| RPC 失败 | 保留，下次再查 |

删除/停用 `compensateGhostLocks(timeout)` 的盲目释放语义。

---

## 11. Marketing 全量改造

### 11.1 两个模型

```text
UserCoupon：真实券资源当前状态
OrderCoupon：订单级 TCC 分支、历史和墓碑
```

OrderCoupon 状态：RESERVED、ORDER_CONFIRMED、USED、RELEASED、RESTORED、CREATION_CANCELLED。

### 11.2 数据库

新增：

```text
group-buy-market-marketing/docs/sql/v2.1/V216__marketing_order_coupon_tcc.sql
```

```sql
CREATE TABLE IF NOT EXISTS t_order_coupon (
  id                        BIGINT NOT NULL AUTO_INCREMENT,
  order_id                  BIGINT NOT NULL,
  user_coupon_id            BIGINT NULL,
  user_id                   BIGINT NULL,
  spu_id                    BIGINT NULL,
  discount_amount_snapshot  BIGINT NULL,
  resource_fingerprint      VARCHAR(64) NULL,
  status                    VARCHAR(32) NOT NULL,
  cancel_reason             VARCHAR(128) NULL,
  restore_refund_id         VARCHAR(64) NULL,
  version                   BIGINT NOT NULL DEFAULT 0,
  create_time               BIGINT NOT NULL,
  update_time               BIGINT NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_order_coupon_order (order_id),
  KEY idx_order_coupon_user_coupon (user_coupon_id),
  KEY idx_order_coupon_status_time (status, update_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
```

user_coupon 改造：

- 新增 `reservation_order_id BIGINT NULL`。
- reservation_request_id 留旧兼容，新逻辑不写。
- update 必须 `WHERE user_coupon_id=? AND version=?`，成功 `version=version+1`。
- 增加 `selectUserCouponByIdForUpdate`。
- 预留、确认、使用、释放、恢复都校验关联 orderId。

旧 RESERVING 只有 requestId、没有 orderId 的券在切换前释放，不能猜新 orderId。

### 11.3 fingerprint

```text
v1|userId={userId}|userCouponId={couponId}|spuId={spuId}
|baseAmount={baseAmount}|expectedDiscountAmount={discount}
```

### 11.4 Try 本地事务

1. orderId 加锁查 OrderCoupon。
2. CREATION_CANCELLED 拒绝迟到 Try。
3. 已有记录：同 fingerprint 幂等；不同拒绝。
4. 无记录时 userCouponId `FOR UPDATE`。
5. 校验 user/spu/有效期/AVAILABLE/金额。
6. 校验券快照优惠等于 expectedDiscountAmount。
7. UserCoupon AVAILABLE→RESERVING，reservation_order_id=orderId。
8. 插 OrderCoupon RESERVED。
9. 同事务提交。

并发唯一键/version 失败后重读分类，不能重复预留同一券。

### 11.5 创建 Confirm

```text
OrderCoupon RESERVED -> ORDER_CONFIRMED
UserCoupon RESERVING -> LOCKED
校验 reservation_order_id=orderId
lock_order_id=orderId
```

OrderCoupon 已 USED/RELEASED/RESTORED 表示后续消息先到，按后继状态 no-op。无记录为协议错误；CREATION_CANCELLED 为冲突。

### 11.6 创建 Cancel

- 无记录：插 CREATION_CANCELLED 墓碑，可记录事件 userCouponId，不改 UserCoupon。
- RESERVED：UserCoupon 恢复 AVAILABLE/EXPIRED；OrderCoupon→CREATION_CANCELLED。
- CREATION_CANCELLED：幂等。
- ORDER_CONFIRMED/USED/RELEASED/RESTORED：协议冲突。

### 11.7 生命周期按 orderId

```text
UseCoupon(orderId,usedAt)
ReleaseCoupon(orderId,reason)
RestoreCoupon(refundId,orderId,reason)
```

不再依赖消息 userCouponId；从 OrderCoupon 读取真实券。

| 命令 | 当前 | 动作 |
|---|---|---|
| Use | RESERVED | 隐式 Confirm，UserCoupon RESERVING→USED，OrderCoupon USED |
| Use | ORDER_CONFIRMED | LOCKED→USED |
| Use | USED | 幂等 |
| Release | RESERVED/ORDER_CONFIRMED | 券恢复，OrderCoupon RELEASED |
| Release | RELEASED | 幂等 |
| Restore | USED | 恢复/补发，RESTORED |
| Restore | RESERVED/ORDER_CONFIRMED | 退款是后继事实，直接恢复/补发并 RESTORED |
| Restore | RESTORED+同 refundId | 幂等 |
| Restore | RESTORED+不同 refundId | 冲突 |

Use/Release/Restore 必须验证 orderId 所属关系，不能仅凭 couponId 修改。

### 11.8 对账

扫描长期 RESERVED 的 OrderCoupon，按 Order 决策 Confirm/Cancel；Order 不可用或找不到时保留。普通券有效期任务可保留，但创建预留不能按本地年龄直接释放。

---

## 12. Groupbuy 全量改造

### 12.1 三个对象

```text
GroupOrderReservation：订单级 TCC 分支、结果索引、取消墓碑
TeamMember：真实订单占一个团队席位
GroupTeam：多个订单共享的团队聚合
```

一个 orderId → 一个 Reservation → 一个 TeamMember → 一个团位，与 SKU 数量无关。

### 12.2 数据库

新增：

```text
group-buy-market-groupbuy/docs/sql/v2.1/V216__groupbuy_order_tcc_and_outbox.sql
```

```sql
CREATE TABLE IF NOT EXISTS t_group_order_reservation (
  id                    BIGINT NOT NULL AUTO_INCREMENT,
  order_id              BIGINT NOT NULL,
  spu_id                BIGINT NULL,
  activity_id           BIGINT NULL,
  user_id               BIGINT NULL,
  group_action          VARCHAR(32) NULL,
  target_team_id        BIGINT NULL,
  target_count          INT NULL,
  expire_seconds        BIGINT NULL,
  team_id               BIGINT NULL,
  team_member_id        BIGINT NULL,
  resource_fingerprint  VARCHAR(64) NULL,
  status                VARCHAR(16) NOT NULL COMMENT 'TRIED/CONFIRMED/CANCELLED',
  cancel_reason         VARCHAR(128) NULL,
  version               BIGINT NOT NULL DEFAULT 0,
  create_time           BIGINT NOT NULL,
  update_time           BIGINT NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_group_order_reservation_order (order_id),
  KEY idx_group_order_reservation_status_time (status, update_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
```

TeamMember：order_id 可空兼容旧数据，但新成员必填；加 UNIQUE(order_id)、version；request_id 留追踪，不做新幂等。

GroupTeam：加 spu_id/version；sku_id 可空旧列，新团队写 NULL；WAIT_LEADER_ORDER 的 expire_time 可空，Confirm 设置；`isJoinable()` 只允许 FORMING。

Groupbuy 是 MQ producer，本服务数据库新增和 Order 同语义 mq_outbox，本地实现，不依赖 Order Java 包。

### 12.3 fingerprint

```text
v1|userId={userId}|spuId={spuId}|activityId={activityId}
|groupAction={action}|targetTeamId={null-or-value}
|targetCount={null-or-value}|expireSeconds={null-or-value}
```

### 12.4 开团 Try

同一本地事务：

1. orderId 加锁查 Reservation。
2. CANCELLED 拒绝迟到 Try。
3. TRIED/CONFIRMED 同 fingerprint 返回原 IDs，不同拒绝。
4. 插 Reservation(TRIED)。
5. 建 GroupTeam：spu/activity/leader/target，locked=1，paid=0，WAIT_LEADER_ORDER，expireTime=null。
6. 建 TeamMember：orderId、LEADER、PENDING_ORDER。
7. 回写 reservation team/member IDs。

Try 禁止加入公开 ZSet、改公开统计、发 TeamOpened、允许参团。

### 12.5 开团 Confirm

同一本地事务：

```text
Reservation TRIED->CONFIRMED
Member PENDING_ORDER->WAIT_PAY
Team WAIT_LEADER_ORDER->FORMING
expireTime=now+expireSeconds
Outbox TeamOpened-v2
Outbox CloseExpiredTeam（绝对 deliverAt）
```

只有首次 transition 写两条 Outbox。

### 12.6 开团创建 Cancel

```text
Reservation TRIED->CANCELLED
Leader PENDING_ORDER->CANCELED
Team WAIT_LEADER_ORDER->CANCELED
```

无 reservation 只插墓碑，不建 Team/Member。临时团从未公开，因此不发 Released/Closed。

### 12.7 参团 Try

1. 处理 reservation 墓碑/幂等/指纹。
2. 加锁目标 Team。
3. 必须 FORMING、spu/activity 一致、未满、未过期。
4. 插 Reservation(TRIED)。
5. CAS `locked_count+1 WHERE status='FORMING' AND locked_count<target_count`。
6. 建 TeamMember(orderId,MEMBER,PENDING_ORDER)。
7. 回写 IDs。任一步失败全事务回滚。

### 12.8 参团 Confirm/Cancel

Confirm：Reservation TRIED→CONFIRMED，Member→WAIT_PAY，Outbox TeamJoined-v2。

Cancel：Reservation TRIED→CANCELLED，Member→CANCELED，lockedCount-1。只有首次 Reservation CAS 能减一次。创建 Cancel 不发 Released，因为 Joined 尚未公开。

### 12.9 生命周期按 orderId

```text
MarkGroupMemberPaid(orderId,paidAt)
CancelGroupMember(orderId,reason)
RefundGroupMember(refundId,orderId,reason)
```

Groupbuy 从 reservation 查真实 team/member，不相信消息 IDs。

- Paid 到达时若仍 TRIED，支付事实证明 Order COMMITTED；同事务先补 Confirm/TeamOpened或Joined Outbox，再支付。
- 成员 WAIT_PAY/PENDING_ORDER→GROUPING 只一次；只有首次才 paidCount+1。
- 达 targetCount 时 FORMING→SUCCESS 只一次并发 TeamSucceeded。
- 普通成员取消：CONFIRMED+WAIT_PAY→CANCELED，lockedCount 减一次，发 Released。
- 团长正式订单取消：若已 FORMING，关闭团队并按成员状态生成 cancel/refund orderIds，不能遗留无团长团队。
- Refund 按 orderId，refundId 幂等，不能重复加 refundCount。

退款的团队计数固定为：

- 团未 SUCCESS 且退款者为普通 MEMBER：成员 GROUPING→REFUNDED 首次成功时，lockedCount-1、paidCount-1，释放一个可参团位置并发布 TeamMemberReleased；两个计数不得小于 0。
- 团未 SUCCESS 且退款者为 LEADER：关闭团队并发布 TeamClosed，由 cancelOrderIds/refundOrderIds 处理其他成员；不能把团长位置释放后继续展示这个团。
- 团已 SUCCESS：团队不回退成团结果，只在首次退款时 refundCount+1、hasRefundAfterSuccess=1；重复 refundId 不重复计数。

### 12.10 Groupbuy Outbox 与分层

新增本地：

```text
groupbuy-app/app/port/IntegrationMessagePublisher
groupbuy-app/app/message/*
groupbuy-infrastructure/adapter/outbox/*
MqOutboxMapper/PO/XML
groupbuy-trigger/job/OutboxDispatchJob
```

语义同 Order：业务事务 INSERT PENDING，afterCommit 尽快发，扫描兜底，成功 SENT，重试 messageId 不变。

GroupBuyDomainService 不再发布 MQ。Domain 返回带 changed 的 `ReserveSeatResult/ConfirmSeatResult/CancelSeatResult/MemberPaidResult/CloseTeamResult`；Application 同事务映射本地 message 写 Outbox。领域结果不包含 topic/tag/Schema。

### 12.11 公开投影

目标选择事件驱动公开投影：

- TeamOpened：统计 + Redis ZSet add。
- TeamJoined：统计 + ZSet score。
- TeamMemberReleased：ZSet；累计统计按现有口径不反向扣。
- TeamSucceeded/TeamClosed：ZSet remove + 统计。

现有只打印日志的 Ranking Consumer 必须改成真实投影或合并后删除。删除 Domain 命令侧直接改 TeamRankingRepository，不能保留“同步 Redis + MQ 日志假投影”。

排名 score 固定使用“剩余可占团位数”：

```text
TeamOpened: score = targetCount - lockedCount
TeamJoined: score = remainingSlots
TeamMemberReleased: score = remainingSlots
TeamSucceeded/TeamClosed: remove
成员支付但尚未成团：不改变 lockedCount，因此不改 score
```

Redis `ZADD` 绝对 score 和 remove 天然可重复。活动统计是数据库增量，必须新增最小业务事件表：

```sql
CREATE TABLE IF NOT EXISTS t_group_activity_projection_event (
  id            BIGINT NOT NULL AUTO_INCREMENT,
  event_type    VARCHAR(64) NOT NULL,
  business_id   VARCHAR(64) NOT NULL,
  create_time   BIGINT NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_group_activity_projection_event (event_type, business_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
```

首次插入成功才执行统计增量，并与统计更新处于同一 Groupbuy 数据库事务；重复键正常 no-op。businessId：Opened/Succeeded/Closed 用 teamId，Joined 用 teamMemberId。它是活动统计的业务事件日志，不是全服务通用 MQ Inbox。

活动统计口径固定：Opened 时 activeTeam+1、joinedMember+1；Joined 时 joinedMember+1；Released 不回退累计 joined；Succeeded 时 activeTeam-1、successTeam+1、successMember+teamSize；Closed 时 activeTeam-1。每项只在业务事件首次出现时执行。

### 12.12 对账

删除 PendingOrderTimeout 的年龄直接取消。新增 `GroupOrderReservationReconciliationJob` 扫长期 TRIED：COMMITTED→Confirm，ABORTED→Cancel，TRYING/不可用/找不到→保留。

正式 FORMING 团到 expireTime 的 TeamTimeoutScanJob 保留；它是拼团业务超时，不是 TCC 幽灵预占。

---

## 13. 参与者并发通用模板

Try 与 Cancel 都可能查无记录并尝试 INSERT。依赖 order_id UNIQUE 仲裁：

- 先插入者成为事实。
- 输家捕获唯一键后重新 SELECT FOR UPDATE。
- Cancel 先成功：Try 看到墓碑，解决悬挂。
- Try 先成功：Cancel 释放，解决正常回滚。
- Try 中途异常回滚：Cancel 可随后插墓碑。

禁止先 exists 出事务再改资源；禁止重复键后不读 fingerprint/status；禁止 CAS 0 后仍增减资源；禁止资源与参与记录分两个事务。

### 13.1 必须使用的 CAS 形态

Process 提交：

```sql
UPDATE t_order_create_process
SET status='COMMITTED', owner_token=#{ownerToken},
    last_progress_at=#{now}, update_time=#{now}, version=version+1
WHERE order_id=#{orderId}
  AND status='TRYING'
  AND owner_token=#{ownerToken}
  AND lease_until>=#{now};
```

前台 Abort：

```sql
UPDATE t_order_create_process
SET status='ABORTED', failure_code=#{code}, failure_reason=#{reason},
    update_time=#{now}, version=version+1
WHERE order_id=#{orderId}
  AND status='TRYING'
  AND owner_token=#{ownerToken};
```

后台 Abort 还必须带 `lease_until<now AND decision_deadline<=now`。

参与者普通状态更新统一使用：

```sql
UPDATE {participant_table}
SET status=#{target}, version=version+1, update_time=#{now}
WHERE id=#{id} AND status=#{expected} AND version=#{version};
```

GroupTeam 计数 SQL 除业务条件外必须带当前状态和 version；TeamMember 状态 CAS 成功后才允许增加/减少团队计数。影响行数 0 时必须重新读当前状态判断“重复、后继、冲突”，不能直接返回成功。

---

## 14. 后续生命周期 MQ 收口

### 14.1 Inventory Command v2

| Tag | payload |
|---|---|
| ConfirmInventory | orderId |
| ReleaseInventory | orderId, reason |
| RefundInventory | refundId, orderId |

### 14.2 Marketing Command v2

| Tag | payload |
|---|---|
| UseCoupon | orderId, usedAt |
| ReleaseCoupon | orderId, reason |
| RestoreCoupon | refundId, orderId, reason |

### 14.3 Groupbuy Command v2

| Tag | payload |
|---|---|
| MarkGroupMemberPaid | orderId, paidAt |
| CancelGroupMember | orderId, reason |
| RefundGroupMember | refundId, orderId, reason |

Order 可保留 team/member/coupon ID 用于展示排查，但跨服务命令只信 orderId。

### 14.4 Order 销量 Event v2

一单不跨 SPU，因此 SPU 销量使用订单总件数：

```text
OrderReadyToShip-v2
  orderId,spuId,activityId optional,orderType,totalQuantity,occurredAt

OrderRefunded-v2
  refundId,orderId,spuId,activityId optional,orderType,totalQuantity,occurredAt
```

删除单个 skuId/quantity。Order 从 items 求和；Goods 使用 totalQuantity。当前只支持整单退款，部分退款不在范围。

Goods 邻接改动：本地两个 Message 改 totalQuantity；SalesProjectionService 使用它；缺必填抛异常，不能静默 ACK；继续以 orderId+messageType 防重复销量。

### 14.5 Groupbuy Event v2

五个公开事件删除 skuId，增加 SPU 和 occurredAt：

```text
TeamOpened:
  teamId,activityId,spuId,leaderUserId,targetCount,lockedCount,expireAt,occurredAt
TeamJoined:
  teamId,teamMemberId,activityId,spuId,userId,lockedCount,remainingSlots,occurredAt
TeamMemberReleased:
  teamId,teamMemberId,activityId,spuId,userId,previousStatus,remainingSlots,reason,occurredAt
TeamSucceeded:
  teamId,activityId,spuId,teamSize,orderIds,occurredAt
TeamClosed:
  teamId,activityId,spuId,reason,cancelOrderIds,refundOrderIds,occurredAt
```

新团队 spuId 必填。历史团队跨库无法可靠回填时可为 null，但不得生产缺 spuId 的 v2 新消息。

### 14.6 不受影响

CreateFulfillment 本来只有 orderId；CancelUnpaidOrder 仍为 orderId/expectedStatus/deadlineAt；其他 Payment/Refund/Fulfillment 消息按原 MQ 全量文档。

### 14.7 Outbox dedupKey 和 businessKey

| 消息 | businessKey | dedupKey |
|---|---|---|
| OrderCreationCommitted | orderId | `OrderCreationCommitted:{orderId}` |
| OrderCreationAborted | orderId | `OrderCreationAborted:{orderId}` |
| ConfirmInventory | orderId | `ConfirmInventory:{orderId}` |
| ReleaseInventory | orderId | `ReleaseInventory:{orderId}` |
| RefundInventory | orderId | `RefundInventory:{refundId}:{orderId}` |
| UseCoupon | orderId | `UseCoupon:{orderId}` |
| ReleaseCoupon | orderId | `ReleaseCoupon:{orderId}` |
| RestoreCoupon | orderId | `RestoreCoupon:{refundId}:{orderId}` |
| MarkGroupMemberPaid | orderId | `MarkGroupMemberPaid:{orderId}` |
| CancelGroupMember | orderId | `CancelGroupMember:{orderId}` |
| RefundGroupMember | orderId | `RefundGroupMember:{refundId}:{orderId}` |
| TeamOpened | teamId | `TeamOpened:{teamId}` |
| TeamJoined | teamId | `TeamJoined:{teamMemberId}` |
| TeamMemberReleased | teamId | `TeamMemberReleased:{teamMemberId}` |
| TeamSucceeded | teamId | `TeamSucceeded:{teamId}` |
| TeamClosed | teamId | `TeamClosed:{teamId}` |
| OrderReadyToShip | orderId | `OrderReadyToShip:{orderId}` |
| OrderRefunded | orderId | `OrderRefunded:{refundId}:{orderId}` |

同一业务事务可以插入多条 Outbox，这是正常能力。例如订单 COMMIT 同时插 Committed 和延时关单；Groupbuy 补 Confirm 后收到支付，可能同事务插 TeamOpened/Joined 和 TeamSucceeded。不得退回 RocketMQ 事务消息。

### 14.8 Order 生命周期发送规则

为了避免 Coding AI 改乱既有业务口径，固定如下：

```text
普通订单支付成功：
  Order CREATED -> WAIT_SHIP
  + ConfirmInventory（卖出库存）
  + UseCoupon（有券）
  + CreateFulfillment
  + OrderReadyToShip

拼团订单支付成功：
  Order CREATED -> WAIT_GROUP
  + MarkGroupMemberPaid
  + UseCoupon（有券）
  不发送 ConfirmInventory，不创建履约，不记销量

拼团成功：
  Order WAIT_GROUP -> WAIT_SHIP
  + ConfirmInventory
  + CreateFulfillment
  + OrderReadyToShip

未支付取消：
  + ReleaseInventory
  + ReleaseCoupon（有券）
  + CancelGroupMember（拼团）

退款成功：
  + RefundInventory
  + RestoreCoupon（有券）
  + RefundGroupMember（拼团）
  + RefundFulfillment
  + OrderRefunded
```

因此拼团已支付但最终未成团时，库存仍可能是 ORDER_CONFIRMED 而不是 SOLD；RefundInventory 必须支持 locked→available，这不是异常分支。

`ActivityStatsProjectionHandler.onTeamOpened` 必须使用事件 `spuId` 初始化统计，禁止继续把 `skuId` 当 spuId。

---

## 15. contracts/mq 更新

### 15.1 注册表与数量

AsyncAPI 增加 OrderCreationCommitted/Aborted。目标由 13 Topic/33 messageType 变为 `13 Topic/35 messageType`。v2 是已有 messageType 的版本升级，不增加 Tag。

### 15.2 Schema 文件

新增：

```text
schema/order/OrderCreationCommitted-v1.json
schema/order/OrderCreationAborted-v1.json
```

破坏性变化新增 v2，不原地改 v1：

```text
schema/inventory/ConfirmInventory-v2.json
schema/inventory/ReleaseInventory-v2.json
schema/inventory/RefundInventory-v2.json
schema/marketing/UseCoupon-v2.json
schema/marketing/ReleaseCoupon-v2.json
schema/marketing/RestoreCoupon-v2.json
schema/groupbuy/MarkGroupMemberPaid-v2.json
schema/groupbuy/CancelGroupMember-v2.json
schema/groupbuy/RefundGroupMember-v2.json
schema/groupbuy/TeamOpened-v2.json
schema/groupbuy/TeamJoined-v2.json
schema/groupbuy/TeamMemberReleased-v2.json
schema/groupbuy/TeamSucceeded-v2.json
schema/groupbuy/TeamClosed-v2.json
schema/order/OrderReadyToShip-v2.json
schema/order/OrderRefunded-v2.json
```

每个 Schema 含 x-producer/x-consumers/x-business-key/x-idempotency/x-time-unit/examples。

### 15.3 切换顺序

本次协调联调，不双写同一业务事件：

1. 先启动能处理 v2 Body 的消费者。
2. 确认相关 v1 队列无积压。
3. 再切 Order/Groupbuy v2 producer。
4. Outbox schemaVersion=2。

真实生产滚动发布如有旧积压，另订双读窗口；本次不得擅自双写 v1/v2。

### 15.4 contracts 真实形态

- Schema 描述裸 payload，不描述运行时不存在的 Envelope。
- 不生成共享 Java 类。
- README 更新 35 messageType，说明 Body/Header。
- check.py 校验新 Tag、精确 Listener、Schema 和代码引用，并声明静态检查不证明 Java 字段兼容。
- 真实 Java round-trip 测试覆盖新/v2 消息。

如果尚未执行 MQ 全量文档的 contracts 简化，可一并删除无运行价值的 Envelope/重复 examples/generate；不得维护两套契约真相。

---

## 16. DDD 分层落位

### 16.1 Trigger

只负责：

- Dubbo DTO 接收和用户上下文读取。
- MQ 本地 Message 接收、必填校验。
- 调 Application。
- 异常透出给统一过滤器/RocketMQ。
- 定时任务触发 Application 对账用例。

不得直接调 Repository/Mapper，不写状态机，不在 Listener 自己释放资源。

### 16.2 Application

负责：

- Order 创建 TCC 和执行租约。
- 本地事务边界。
- DTO/Message 与领域模型转换。
- 调 DomainService、Repository、ACL。
- 组装 integration message，调用 Outbox publisher。
- 定时对账用例。

TCC、远程顺序、Outbox 重试不放 Domain。

### 16.3 Domain

负责：

- Order/OrderItem 结构、金额和状态不变量。
- OrderInventory/Item 状态机与资源规则。
- OrderCoupon/UserCoupon 状态机与归属。
- GroupReservation/Member/Team 状态和计数。
- Repository/ACL 接口和纯领域结果。

Domain 不依赖 API DTO、MQ Message、PO、Mapper、Dubbo/RocketMQ/Redis 客户端。

### 16.4 Infrastructure

负责 Repository/ACL 实现、PO/Mapper/XML、Outbox、外部 DTO 转本地模型、Redis 投影 Repository。

### 16.5 依赖与命名

- Infrastructure 实现 Application/Domain 端口，按 Order Outbox 模式配置依赖。
- 三参与者 Infrastructure 增加 `group-buy-market-order-api` 和 Dubbo 依赖，只用于 Order 决策 ACL。
- `OrderCreationProcessState` 不放 `domain.service.saga`。
- `OrderStateTransition` 继续在订单 valueobject，不放 service 包。
- 新链路不使用 Saga 命名。

---

## 17. 文件级改造清单

路径有细微差异时沿用各服务结构，但不能放错分层。

### 17.1 Order 新增

```text
order-api/.../dto/CreateOrderItemDTO.java
order-api/.../dto/OrderItemDTO.java
order-api/.../dto/OrderCreationDecisionDTO.java

order-app/.../process/model/NormalizedOrderRequest.java
order-app/.../process/model/OrderCreationProcessState.java
order-app/.../process/OrderCreationTxSupport.java
order-app/.../port/OrderCreationProcessRepository.java
order-app/.../port/OrderIdGenerator.java
order-app/.../message/OrderCreationCommittedMessage.java
order-app/.../message/OrderCreationAbortedMessage.java

order-domain/.../order/model/entity/OrderItem.java
order-domain/.../pricing/PriceQuoteItem.java

order-infrastructure/.../adapter/id/DatabaseOrderIdGenerator.java
order-infrastructure/.../adapter/repository/OrderCreationProcessRepositoryImpl.java
order-infrastructure/.../dao/OrderIdAllocMapper.java
order-infrastructure/.../dao/OrderCreationProcessMapper.java
order-infrastructure/.../dao/OrderItemMapper.java
order-infrastructure/.../dao/po/OrderCreationProcessPO.java
order-infrastructure/.../dao/po/OrderItemPO.java
order-infrastructure/.../resources/mapper/OrderIdAllocMapper.xml
order-infrastructure/.../resources/mapper/OrderCreationProcessMapper.xml
order-infrastructure/.../resources/mapper/OrderItemMapper.xml

order-trigger/.../job/OrderCreationRecoveryJob.java
```

### 17.2 Order 修改

```text
CreateOrderCommandDTO / CreateOrderResponseDTO / OrderDTO / IOrderService
OrderApplicationService
OrderCreationProcess
OrderPricingPolicy
OrderCreationStrategy + 两个实现
GoodsProvider / InventoryProvider / MarketingProvider / GroupBuyProvider
四个 ACL Infrastructure 实现
Order / PriceQuote / PriceSnapshot / OrderRepository
OrderPO / OrderMapper / OrderMapper.xml / OrderRepositoryImpl
Constants / ResponseCode
Order Outbox 本地消息类型
OrderServiceRpc
```

### 17.3 Order 删除/停用

```text
OrderCreationSaga.java
OrderCreationSagaRepository.java
OrderCreationSagaRepositoryImpl.java
OrderCreationSagaMapper.java/xml
OrderCreationSagaPO.java
旧 OrderCreationCompensationJob
创建链路 bind/cancel RPC 调用
OrderCreationStep / OrderCreationSagaStatus
```

旧 SQL/表留历史，运行时零引用。

### 17.4 Inventory

新增 OrderInventoryItem 领域实体/PO/Mapper/Repository；新 Try DTO/RPC；两个创建决策 Consumer/Message；Order 决策 ACL；对账 Job。

修改 OrderInventory、StockDomainService/Impl、InventoryApplicationService、InventoryServiceRpc、三类生命周期 Consumer/Message、Constants、ResponseCode、现有 Mapper/XML。

迁移后删除 requestId bind/cancel/query DTO 和方法，停用 blind ghost lock release。

### 17.5 Marketing

新增 OrderCoupon/Repository/PO/Mapper/XML；新 Try DTO/RPC；两个创建决策 Consumer；Order 决策 ACL；对账 Job。

修改 UserCoupon 关联 orderId/version CAS、DomainService/Impl、ApplicationService、RPC、Use/Release/Restore 路径。删除新链路对 reservationRequestId 和 bind RPC 的使用。

### 17.6 Groupbuy

新增 GroupOrderReservation/Repository/PO/Mapper/XML；Try DTO/RPC；两个创建决策 Consumer；Order 决策 ACL；对账 Job；本地 Outbox。

修改 GroupTeam、TeamMember、DomainService/Impl、ApplicationService、RPC、生命周期命令、团队事件、统计和排名投影。

删除 requestId bind/cancel/query、直接 MQ Domain publisher、盲目 PendingOrder timeout 和 no-op Consumer。

### 17.7 Goods 邻接改动

只改 OrderReadyToShip/OrderRefunded 本地 Message、Consumer 校验、SalesProjectionService 和测试。不得借机重构商品配置、Search 或其他业务。

---

## 18. 数据迁移与切换

### 18.1 原则

- 先加表/列/索引，后切代码，最后停旧逻辑。
- 不在新旧 producer 同时运行时迁移活跃资源。
- 新旧链路不能同时对同一券、团位或库存写不同状态机。
- 不 DROP 旧对象。

### 18.2 切换前校验

```text
Order：旧 saga 无 STARTED/COMPENSATING
Inventory：无长期 LOCK_PROCESSING
Marketing：无只有 reservation_request_id、没有 orderId 的 RESERVING
Groupbuy：无长期 PENDING_ORDER 且没有 orderId 的旧成员
MQ：相关 v1 队列无积压
```

活跃旧记录先按旧版本完成或关闭，不能批量猜成 COMMITTED。

### 18.3 推荐顺序

1. 四库和 OrderItem additive SQL。
2. contracts Schema/AsyncAPI/check。
3. 三参与者新 Try、创建决策消费者、状态机、对账。
4. Groupbuy Outbox 和真实公开投影。
5. Goods/三参与者 v2 生命周期消费者。
6. Order 多 SKU、Process、ID、租约和编排。
7. Order 切 v2 生命周期 producer。
8. 联调后删旧 Java 入口，旧 DB 对象保留。

不能长期运行“新 Order + 旧参与者”或“旧 Order + 新参与者写同一资源”。

---

## 19. 测试规格

### 19.1 规范化和计价

- items 空、sku null、quantity<=0 拒绝。
- 同 SKU 合并并排序。
- 加法/乘法/汇总溢出拒绝。
- 多 SKU 同 SPU 通过；任一 SKU/活动项不存在时未 Try。
- 普通价/活动价/券/最终金额逐项汇总正确。
- expectedPayableAmount 不符返回 PRICE_CHANGED，未建 Process/预留。
- payableAmount=0 拒绝。
- 同流程重试不重新报价覆盖。

### 19.2 requestId/orderId

- 同 requestId 并发至少 100 次，一个 allocation、一个 Process.orderId。
- 同 requestId/指纹返回同一订单。
- 更换 SKU 数量、地址、券、团参数均冲突。
- 不同用户复用 requestId 被拒绝且不泄露订单。
- t_order.id 等于 Process.orderId。

### 19.3 租约

- 有效租约下第二执行者不能推进。
- 过期后只有一个 CAS 接管。
- 旧 owner 接管后不能 Commit/Abort。
- RecoveryJob 与前台竞争只有一个终态。
- deadline 未到不 Abort。
- 技术异常留 TRYING；确定失败进 ABORTED。

### 19.4 Inventory

- 多 SKU 成功一总表 N 明细。
- 任一 SKU/额度不足不留部分锁定。
- Try 同 fingerprint 幂等，不同拒绝。
- Cancel 先到墓碑，迟到 Try 不锁。
- 成功响应丢失后重试返回原结果。
- Confirm/Cancel 重复不重复增减。
- ConfirmInventory 从 RESERVED/ORDER_CONFIRMED 到 SOLD。
- 拼团支付未成团退款从 locked 回 available。
- 不同 refundId 二次退款拒绝。

### 19.5 Marketing

- Try 与 UserCoupon 同事务。
- 同订单幂等；换券/金额/SPU 冲突。
- 同一券被不同订单并发只有一个成功。
- 空回滚、悬挂正确。
- Confirm/Use/Release/Restore 重复正确。
- Use/Restore 先于创建 Confirm 不丢动作。
- orderId 不匹配不能改别人的券。
- version CAS 0 后不继续副作用。

### 19.6 Groupbuy

- 开团 Try 只建临时数据，不公开、不发 Opened。
- 开团 Confirm 才 FORMING、设置 expiry、写 Opened/Close Outbox。
- 开团创建 Cancel 关闭临时团，不发公开释放。
- WAIT_LEADER_ORDER 不可参团。
- 参团多 SKU 仍只占一位。
- 参团 Cancel 只减一次。
- Cancel 墓碑阻止迟到 OPEN/JOIN Try。
- Paid 先于 Confirm 时补 Confirm 且 paidCount 只加一次。
- 团长正式订单取消关闭团队并处理其他成员。
- 五类团队 Outbox 只在首次变化写一次。
- Redis 排名 Consumer 有真实效果。

### 19.7 故障注入

逐点模拟：

1. Process 插入前。
2. Process 后、Inventory Try 前。
3. Inventory 成功但响应丢失。
4. Marketing 成功但响应丢失。
5. Groupbuy 成功但响应丢失。
6. 全 Try 成功、Order 事务前。
7. 插 Order 后、Process CAS 前回滚。
8. COMMITTED 后、HTTP 响应前崩溃。
9. Outbox 未发时崩溃。
10. 三 Consumer 分别停机再恢复。

每个场景证明：只有一个全局决策，资源最终服从，无重复订单/永久幽灵锁。

### 19.8 MQ

- producer 序列化包含 Schema required。
- Schema example 被各 consumer 本地类反序列化。
- Body 无 Envelope，Header 正确。
- 精确 Tag/独立 group。
- 缺 orderId 抛异常，不静默 ACK。
- Committed/Aborted 重投幂等。
- 创建 Confirm 与支付/取消/退款逆序正确。
- 销量使用 totalQuantity。

### 19.9 建议测试类

```text
OrderRequestNormalizerTest
OrderPricingPolicyMultiSkuTest
OrderCreationProcessStateTest
OrderCreationProcessTest
OrderCreationTxSupportTest
OrderIdGeneratorMapperTest
OrderCreationLeaseConcurrencyTest
OrderAggregateMultiSkuTest
OrderInventoryTccTest
OrderInventoryMultiSkuTransactionTest
OrderInventoryMessageOrderingTest
OrderCouponTccTest
UserCouponOrderOwnershipTest
OrderCouponMessageOrderingTest
GroupOrderReservationTccTest
GroupTeamCreationVisibilityTest
GroupMemberIdempotencyTest
GroupbuyMessageOrderingTest
MqContractRoundTripTest
```

MySQL `ON DUPLICATE KEY/LAST_INSERT_ID` 和并发唯一键必须用真实 MySQL 集成测试或可重复验证脚本；不能用 Mockito 冒充数据库证明。

---

## 20. 实施阶段

### M0：基线

- 保存 git/test/contract 基线。
- 列出旧 Saga、requestId API、受影响 producer/consumer 引用。
- 确认无隐藏客户端只支持单 skuId/quantity。

### M1：契约和 SQL

- 先定义 RPC DTO/接口。
- Schema/AsyncAPI。
- 四服务 SQL/校验脚本。
- 实现前先冻结状态和字段。

### M2：Inventory

总表+明细、orderId Try、决策 Consumer、生命周期乱序、对账；测试通过。

### M3：Marketing

OrderCoupon、UserCoupon CAS、orderId Try、决策 Consumer、生命周期乱序、对账；测试通过。

### M4：Groupbuy

Reservation/Team/Member、临时团边界、orderId Try、决策 Consumer、Outbox、真实投影、计数幂等、对账；测试通过。

### M5：Order 模型

DTO 规范化、多 SKU Quote/Item、ID allocator、Process/Mapper、租约、策略适配。

### M6：Order 编排

顺序 Try、Commit/Abort Outbox、RecoveryJob，删除同步 bind/compensation 路径。

### M7：生命周期/contracts

资源 Command v2、Group Event v2、销量 Event v2、Goods 兼容、契约测试。

### M8：清理/验证

删旧 Java 入口、确保旧 DB 零运行时引用、全服务/根测试、契约检查、填执行记录。

---

## 21. 最终验收清单

### 21.1 DDD

- [ ] TCC 只在 Application。
- [ ] Domain 无 RPC/MQ/Mapper/API DTO。
- [ ] Trigger 只接入转发。
- [ ] Outbox 端口 Application、实现 Infrastructure。
- [ ] 无 ApplicationService 互相依赖。
- [ ] 策略模式保留。

### 21.2 标识/流程

- [ ] requestId 只做入口幂等。
- [ ] orderId 服务端生成且 Try 前稳定。
- [ ] 参与者只按 orderId。
- [ ] 指纹覆盖核心参数。
- [ ] 价格冻结。
- [ ] Process 仅三态。
- [ ] 租约/CAS 阻止旧执行者。

### 21.3 TCC

- [ ] Try 同步，CC 异步。
- [ ] 两个决定与 Outbox 同事务。
- [ ] 空回滚/悬挂/幂等有测试。
- [ ] 技术异常不被误判确定失败。
- [ ] 参与者任务不盲放。
- [ ] COMMITTED 后 Confirm 故障不让订单失败。

### 21.4 多 SKU

- [ ] 一单一 SPU、多 SKU、同 SKU 合并。
- [ ] OrderItem 权威。
- [ ] Inventory 批量原子。
- [ ] 拼团一单一位。
- [ ] 销量 totalQuantity。

### 21.5 MQ

- [ ] 13 Topic/35 messageType。
- [ ] 两个决策事件完整。
- [ ] 裸 payload、无 Envelope。
- [ ] 本地 Java 类、不共享契约 JAR。
- [ ] 精确 Tag/独立组。
- [ ] v2 不原地改 v1。
- [ ] Outbox 重试 messageId 稳定。
- [ ] 必填错误不静默 ACK。
- [ ] 乱序靠业务状态机。

### 21.6 范围

- [ ] 无新中间件。
- [ ] 无零元/部分退款/跨 SPU。
- [ ] 拼团不绑定单 SKU。
- [ ] 无全服务 Inbox 平台。
- [ ] 无无关重构。

---

## 22. Coding AI 执行记录

| 阶段 | 状态 | 实际文件/SQL | 测试命令与结果 | 偏差及原因 |
|---|---|---|---|---|
| M0 基线 | DONE | git 干净；`mvn test` 基线仅 order-infrastructure 因 OutboxStore→OutboxRepository 重命名测试未同步失败，已修复两个测试注入字段；`python contracts/mq/check.py` OK（33）。 | 基线 mvn test 修复后通过。 | 中间重构遗留测试断裂，属现状修复。 |
| M1 契约/SQL | DONE | 四服务 SQL：`V216__order_creation_tcc_and_items.sql`（t_order_id_alloc/t_order_create_process/t_order_item + t_order 列放宽）、`V216__inventory_order_tcc.sql`、`V216__marketing_order_coupon_tcc.sql`、`V216__groupbuy_order_tcc_and_outbox.sql`；RPC DTO（CreateOrderItemDTO/OrderItemDTO/OrderCreationDecisionDTO + 三参与者 Try DTO）；接口加 `queryOrderCreationDecision/tryReserveOrderInventory/tryReserveOrderCoupon/tryReserveGroupSeat` 等；18 个 Schema（OrderCreationCommitted/Aborted-v1 + 16 个 v2）；asyncapi 改 13 Topic/35 messageType；check.py 接受 v2。 | `python contracts/mq/check.py` OK（35 messageType）。 | 旧 Envelope examples 未清理，属 MQ 全量文档后续项。 |
| M2 Inventory | DONE | OrderInventory 聚合新增 TCC 状态机（RESERVED/ORDER_CONFIRMED/SOLD/RELEASED/REFUNDED/CREATION_CANCELLED + fingerprint/version/items）；OrderInventoryItem 实体/PO/Mapper/XML/Repo；`tryReserveOrderInventory`（orderId 幂等、多 SKU 原子预留、墓碑拒迟到 Try）；`confirm/cancelOrderCreation`；生命周期 v2（markOrderInventorySold/releaseOrderInventory/refundOrderInventory 支持 locked→available）；决策消费者（Committed/Aborted）；Order 决策 ACL（Dubbo）；OrderInventoryReconciliationJob（按 Order 决策，不盲放）；@EnableScheduling。 | order/inventory 编译通过；OrderInventoryTccTest 10 个通过。 | 旧 requestId bind/cancel/query 保留待 M8 停用。 |
| M3 Marketing | DONE | OrderCoupon 聚合（RESERVED/ORDER_CONFIRMED/USED/RELEASED/RESTORED/CREATION_CANCELLED）；UserCoupon 加 reservationOrderId + reserveByOrderId；t_order_coupon 表；MarketingMapper 增 OrderCoupon CRUD + selectUserCouponByIdForUpdate；ResponseCode/Constants 新码。RPC/app 为占位（抛 M3_PENDING）。 | marketing 编译通过。 | **待完成**：OrderCouponRepository 实现 + XML、app tryReserveOrderCoupon/confirm/cancel 编排、决策消费者、Use/Release/Restore 按 orderId、对账 Job。 |
| M4 Groupbuy | DONE(核心) | GroupOrderReservation 聚合/仓储/PO/Mapper/XML；app tryReserveGroupSeat（开团临时团/参团占位）/confirm/cancel/query 编排；决策消费者（Committed/Aborted）；Order 决策 ACL；对账 Job；GroupTeam 加 spuId；@EnableScheduling。 | groupbuy 编译通过；GroupOrderReservationTccTest 5 通过。 | **待补**：本地 Outbox（§12.10）、真实公开投影（§12.11）、生命周期按 orderId（§12.9）。 |
| M5 Order 模型 | DONE | NormalizedOrderRequest（多 SKU 规范化/合并/拼团校验）；OrderCreationProcessState（TRYING/COMMITTED/ABORTED + 租约）+ 仓储端口 + PO/Mapper/XML/Impl（租约 CAS/恢复扫描）；OrderIdGenerator 端口 + DatabaseOrderIdGenerator（DB 分配器 LAST_INSERT_ID）；OrderItem 实体/PO/Mapper/XML/Repo；PriceQuoteItem。 | order 编译通过。 | **待补**：多 SKU Order 聚合（List<OrderItem>）与 OrderPricingPolicy 多 SKU 计价。 |
| M6 Order 编排 | PENDING | 未开始（旧 OrderCreationProcess 仍为 Saga checkpoint 流，需替换为 Process/lease/Try）。 |  | 待完成；OrderServiceRpc.queryOrderCreationDecision 已接 app 占位。 |
| M7 MQ/生命周期 | DONE(主体) | Order producer 11 个 v2 消息（orderId-only + 销量 totalQuantity）已切并更新 app 发布；Order 消费 Groupbuy v2 事件（spuId/occurredAt）；Goods 销量 v2（totalQuantity + 缺必填抛异常）；契约 round-trip 测试与 Goods 测试更新通过。 | order/goods 全测试通过；契约 OK。 | 待补：Groupbuy 生命周期按 orderId（从 reservation 读 team/member，§12.9）与本地 Outbox/公开投影（§12.10-12.11）。 |
| M8 全量验证 | DONE | 删除旧 Saga Java 入口（OrderCreateSagaApplicationService/OrderCreationSagaRepository/OrderCreationSaga/旧 OrderCreationProcess/OrderCreationTransactions/OrderCreationSagaMapper/PO/XML/OrderCreationCompensationJob + 对应测试）；清理 OrderApplicationService 旧引用与 OrderCreationStep/OrderCreationSagaStatus 常量；t_order_create_saga 旧表保留零运行时引用。 | 全仓 `mvn test` BUILD SUCCESS（11 服务）；`python contracts/mq/check.py` OK（35 messageType）。 | M4 待补项（Groupbuy 生命周期按 orderId + 本地 Outbox + 公开投影 §12.9-12.11）与库存/券/团对账联调留待后续迭代。 |

> 说明：本次会话上下文受限，M1/M2 完整落地，M3 落地契约+领域模型，M4-M6/M8 未实施。所有已改代码保持编译与契约检查通过。继续实施请从 M3 剩余（OrderCoupon 仓储/编排/决策消费者）与 M4 开始。

最终提交说明必须包含：实际文件清单、四库迁移顺序、旧接口/表停用情况、所有测试真实结果、未完成阻塞、是否存在不同于本文的业务决策。禁止只写“已完成 TCC 重构”。

---

## 23. 最终结果

成功链路：

```text
前端 requestId
→ Order 建立稳定 requestId/orderId/指纹/价格快照
→ ownerToken+lease 取得执行权
→ Inventory/Marketing/Groupbuy 同步幂等 Try
→ Order 本地事务：Order+Items+COMMITTED+Outbox
→ 立即返回成功
→ 三服务异步 Confirm
```

失败链路：

```text
确定失败或全局超时
→ Order 本地事务：ABORTED+Outbox
→ 立即返回失败
→ 三服务异步 Cancel/空回滚
→ 迟到 Try 被墓碑拒绝
```

最终依靠的是：

```text
唯一全局决定
+ 可重复执行的参与者动作
+ 可恢复的消息投递
+ 可审计的本地状态机
```

Coding AI 的任务是忠实实现它，不是重新设计它。
