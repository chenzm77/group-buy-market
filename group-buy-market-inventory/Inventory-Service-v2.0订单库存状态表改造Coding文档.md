# Inventory Service v2.0 订单库存状态表改造 Coding 文档

## 1. 改造目标

库存服务 v2.0 将当前：

```text
t_inventory_deduction
t_stock_log
```

合并为一个主流程状态表：

```text
t_order_inventory
```

它用于表达：

```text
一个订单在库存服务中的库存行为状态流转。
```

v2.0 业务前提：

```text
自营拼团电商
无购物车
一个订单只包含一个 SKU
一个订单最多一次整单退款
```

因此订单库存行为可以按订单一比一建模。

---

## 2. 改造后核心模型

新增聚合：

```text
OrderInventory
```

语义：

```text
订单库存状态聚合根
```

它替代当前：

```text
InventoryDeduction
StockLog 主流程职责
```

职责：

```text
1. 锁库存阶段 requestId 幂等。
2. 订单创建成功后绑定 orderId。
3. 支付成功后确认库存。
4. 取消/超时后释放库存。
5. 退款后退回库存。
6. 幽灵锁单扫描和补偿。
```

---

## 3. 新表设计

新增表：

```sql
CREATE TABLE t_order_inventory (
    id BIGINT PRIMARY KEY,
    request_id VARCHAR(64) NOT NULL,
    order_id BIGINT DEFAULT NULL,
    sku_id BIGINT NOT NULL,
    activity_id BIGINT DEFAULT NULL,
    quantity INT NOT NULL,
    status VARCHAR(32) NOT NULL,
    create_time BIGINT NOT NULL,
    update_time BIGINT NOT NULL,

    UNIQUE KEY uk_request_id (request_id),
    UNIQUE KEY uk_order_id (order_id),
    KEY idx_sku_id (sku_id),
    KEY idx_activity_id (activity_id),
    KEY idx_status_create_time (status, create_time)
);
```

说明：

```text
request_id：锁库存阶段幂等键，此时 orderId 可能还不存在。
order_id：订单创建成功后写入，后续支付/取消/退款按 orderId 幂等。
status：订单库存状态。
```

---

## 4. 状态定义

在 `Constants` 中新增：

```java
public static class OrderInventoryStatus {
    public static final String LOCK_PROCESSING = "LOCK_PROCESSING";
    public static final String LOCKED = "LOCKED";
    public static final String CONFIRMED = "CONFIRMED";
    public static final String RELEASED = "RELEASED";
    public static final String REFUNDED = "REFUNDED";
    public static final String COMPENSATED = "COMPENSATED";
    public static final String FAILED = "FAILED";
}
```

状态含义：

```text
LOCK_PROCESSING：锁库存完成，但订单尚未确认创建成功
LOCKED：订单创建成功，库存处于锁定状态
CONFIRMED：支付成功，锁定库存转已售
RELEASED：订单取消/超时，锁定库存释放
REFUNDED：退款，已售库存退回
COMPENSATED：幽灵锁单补偿完成
FAILED：锁库存失败，可选
```

状态流转：

```text
LOCK_PROCESSING → LOCKED
LOCK_PROCESSING → COMPENSATED
LOCKED → CONFIRMED
LOCKED → RELEASED
CONFIRMED → REFUNDED
```

---

## 5. 删除/废弃旧模型

### 5.1 废弃 InventoryDeduction

废弃：

```text
domain/deduction/model/aggregate/InventoryDeduction.java
domain/deduction/repository/InventoryDeductionRepository.java
infrastructure/dao/InventoryDeductionMapper.java
infrastructure/dao/po/InventoryDeductionPO.java
infrastructure/adapter/repository/InventoryDeductionRepositoryImpl.java
```

如果暂时不删除，至少不要在主流程使用。

### 5.2 废弃 StockLog 主流程职责

废弃主流程使用：

```text
domain/stocklog/model/aggregate/StockLog.java
domain/stocklog/repository/StockLogRepository.java
infrastructure/dao/StockLogMapper.java
infrastructure/dao/po/StockLogPO.java
infrastructure/adapter/repository/StockLogRepositoryImpl.java
```

当前 v2.0 不再用 `StockLog` 做 confirm/release/refund 幂等。

后续如果需要库存审计，再重新设计：

```text
InventoryOperationLog
```

作为 append-only 审计表。

---

## 6. 新增 domain 模型

新增文件：

```text
group-buy-market-inventory-domain/src/main/java/com/github/chenzm77/inventory/domain/orderinventory/model/aggregate/OrderInventory.java
```

字段：

```java
private Long id;
private String requestId;
private Long orderId;
private Long skuId;
private Long activityId;
private Integer quantity;
private String status;
private Long createTime;
private Long updateTime;
```

方法：

```java
public void createLockProcessing();
public void markLocked(Long orderId);
public void markConfirmed();
public void markReleased();
public void markRefunded();
public void markCompensated();
public void markFailed();
public boolean isLockProcessing();
public boolean isLocked();
public boolean isConfirmed();
public boolean isReleased();
public boolean isRefunded();
public boolean isCompensated();
public boolean isLockProcessingExpired(long timeoutSeconds);
```

规则：

```text
1. markLocked 只能从 LOCK_PROCESSING 转为 LOCKED。
2. markConfirmed 只能从 LOCKED 转为 CONFIRMED。
3. markReleased 只能从 LOCKED 转为 RELEASED。
4. markRefunded 只能从 CONFIRMED 转为 REFUNDED。
5. markCompensated 只能从 LOCK_PROCESSING 转为 COMPENSATED。
6. 终态重复调用应允许幂等返回。
```

---

## 7. 新增 Repository

新增接口：

```text
group-buy-market-inventory-domain/src/main/java/com/github/chenzm77/inventory/domain/orderinventory/repository/OrderInventoryRepository.java
```

方法：

```java
OrderInventory findByRequestId(String requestId);

OrderInventory findByOrderId(Long orderId);

void save(OrderInventory orderInventory);

void bindOrder(Long id, Long orderId, String status);

void updateStatus(Long id, String status);

List<OrderInventory> findLockProcessingTimeout(long timeoutSeconds);
```

建议补充 CAS 方法：

```java
int updateStatusCas(Long id, String expectedStatus, String targetStatus);

int bindOrderCas(Long id, Long orderId, String expectedStatus, String targetStatus);
```

优先使用 CAS，避免重复消息或并发状态错乱。

---

## 8. Infrastructure 改造

新增：

```text
group-buy-market-inventory-infrastructure/src/main/java/com/github/chenzm77/inventory/infrastructure/dao/OrderInventoryMapper.java
group-buy-market-inventory-infrastructure/src/main/java/com/github/chenzm77/inventory/infrastructure/dao/po/OrderInventoryPO.java
group-buy-market-inventory-infrastructure/src/main/java/com/github/chenzm77/inventory/infrastructure/adapter/repository/OrderInventoryRepositoryImpl.java
```

新增 mapper.xml：

```text
group-buy-market-inventory-app/src/main/resources/mybatis/mapper/OrderInventoryMapper.xml
```

映射：

```text
OrderInventoryPO ↔ OrderInventory
```

---

## 9. StockDomainService 接口改造

当前接口：

```java
InventoryDeduction lockInventory(...);
void markDeductionSuccess(...);
void confirmInventory(...);
void releaseInventory(...);
void refundInventory(...);
int compensateGhostDeductions(...);
```

改为：

```java
OrderInventory lockInventory(String requestId, Long skuId, Long activityId, Integer quantity);

void bindOrderInventory(String requestId, Long orderId);

void confirmInventory(Long orderId);

void releaseInventory(Long orderId);

void refundInventory(String refundId, Long orderId);

int compensateGhostLocks(long timeoutSeconds);
```

说明：

```text
confirm/release/refund 不再要求调用方传 skuId/activityId/quantity。
这些信息从 OrderInventory 状态表中根据 orderId 查询。
```

如果为了兼容 API 暂时保留 DTO 字段，也不要信任外部传入的 skuId/activityId/quantity。

库存服务应以本地 `OrderInventory` 记录为准。

---

## 10. lockInventory 实现逻辑

流程：

```text
1. 根据 requestId 查 OrderInventory。
2. 如果存在：
   - LOCK_PROCESSING / LOCKED / CONFIRMED：幂等返回。
   - RELEASED / REFUNDED / COMPENSATED / FAILED：抛 AppException 或返回失败。
3. 不存在则创建 OrderInventory，状态 LOCK_PROCESSING。
4. 保存 OrderInventory。
5. CAS 锁 SKU 库存：available → locked。
6. 如果 activityId 不为空，CAS 锁活动限额。
7. 如果库存或限额不足：释放已占资源并标记 FAILED，或事务回滚。
8. 返回 OrderInventory。
```

注意：

```text
OrderInventory 保存和库存锁定应在同一个事务中完成。
```

---

## 11. bindOrderInventory 实现逻辑

用于订单创建成功后绑定 orderId。

流程：

```text
1. 根据 requestId 查询 OrderInventory。
2. 不存在：抛 AppException。
3. status = LOCKED 且 orderId 相同：幂等返回。
4. status != LOCK_PROCESSING：按非法状态处理。
5. CAS 更新：LOCK_PROCESSING → LOCKED，并写入 orderId。
```

这个接口替代当前：

```text
markDeductionSuccess
```

如果 API 名称暂时保留，也要在代码注释中明确：

```text
markDeductionSuccess = bindOrderInventory
```

---

## 12. confirmInventory 实现逻辑

支付成功后调用。

流程：

```text
1. 根据 orderId 查询 OrderInventory。
2. 不存在：抛 AppException。
3. status = CONFIRMED：幂等返回。
4. status != LOCKED：抛非法状态异常。
5. stock.confirmStock(skuId, quantity)：locked → sold。
6. activityQuota.confirmQuota(activityId, skuId, quantity)。
7. CAS 更新状态：LOCKED → CONFIRMED。
```

注意：

```text
使用 OrderInventory 中的 skuId/activityId/quantity。
不要信任 MQ 命令中携带的库存字段。
```

---

## 13. releaseInventory 实现逻辑

订单取消/超时未支付后调用。

流程：

```text
1. 根据 orderId 查询 OrderInventory。
2. 不存在：幂等忽略或抛 AppException，根据业务选择。
3. status = RELEASED：幂等返回。
4. status = CONFIRMED：不能 release，应走 refund。
5. status != LOCKED：非法状态。
6. stock.releaseStock(skuId, quantity)：locked → available。
7. activityQuota.releaseQuota(activityId, skuId, quantity)。
8. CAS 更新状态：LOCKED → RELEASED。
```

---

## 14. refundInventory 实现逻辑

支付后退款调用。

流程：

```text
1. 根据 orderId 查询 OrderInventory。
2. 不存在：抛 AppException。
3. status = REFUNDED：幂等返回。
4. status != CONFIRMED：非法状态。
5. stock.refundStock(skuId, quantity)：sold → available。
6. activityQuota.refundQuota(activityId, skuId, quantity)。
7. CAS 更新状态：CONFIRMED → REFUNDED。
```

`refundId` 当前可用于日志和后续扩展。

v2.0 暂不支持多次部分退款。

---

## 15. compensateGhostLocks 实现逻辑

替代当前：

```text
compensateGhostDeductions
```

流程：

```text
1. 查询 LOCK_PROCESSING 且超时的 OrderInventory。
2. 对每条记录释放 stock locked。
3. 如果 activityId 不为空，释放 activity quota locked。
4. CAS 更新状态：LOCK_PROCESSING → COMPENSATED。
5. 返回补偿数量。
```

注意：

```text
只处理 LOCK_PROCESSING。
不要处理 LOCKED。
```

因为 `LOCKED` 表示订单已经创建成功，后续应该由订单取消/超时事件释放库存。

---

## 16. API DTO 改造

### 16.1 LockInventoryResponseDTO

当前包含：

```text
requestId
success
deductionId
```

建议改为：

```text
requestId
success
orderInventoryId
status
```

如果暂时兼容旧字段，可以保留 `deductionId`，但语义改为 `orderInventoryId`。

### 16.2 MarkDeductionSuccessCommandDTO

建议后续改名：

```text
BindOrderInventoryCommandDTO
```

字段：

```text
requestId
orderId
```

### 16.3 Confirm/Release/Refund DTO

当前 DTO 里可能有：

```text
orderId
skuId
activityId
quantity
```

v2.0 建议只信任：

```text
orderId
```

退款保留：

```text
refundId
orderId
```

如果为了兼容暂时不删字段，domain 层也不要用这些外部库存字段。

---

## 17. ApplicationService 改造

### 17.1 lockInventory

将：

```java
InventoryDeduction deduction = stockDomainService.lockInventory(...);
```

改为：

```java
OrderInventory orderInventory = stockDomainService.lockInventory(...);
```

返回：

```text
orderInventoryId
status
success
```

注意：

```text
LOCK_PROCESSING 也表示锁库存成功，只是订单尚未绑定。
```

所以 `success` 应按锁库存是否成功来表达，不要再用 `isSuccess()` 判断。

### 17.2 markDeductionSuccess

内部改为：

```java
stockDomainService.bindOrderInventory(request.getRequestId(), request.getOrderId());
```

### 17.3 confirm/release/refund

调用新接口：

```java
stockDomainService.confirmInventory(request.getOrderId());
stockDomainService.releaseInventory(request.getOrderId());
stockDomainService.refundInventory(request.getRefundId(), request.getOrderId());
```

---

## 18. MQ Consumer 改造

当前消费者处理：

```text
ConfirmInventoryCommandDTO
ReleaseInventoryCommandDTO
RefundInventoryCommandDTO
```

v2.0 要求：

```text
1. consumer 只需要传 orderId/refundId 给 app service。
2. skuId/activityId/quantity 由库存服务内部根据 OrderInventory 查询。
3. consumer 重复消费依靠 OrderInventory status 幂等。
```

---

## 19. ResponseCode 补充

建议新增：

```java
ORDER_INVENTORY_NOT_FOUND("1101", "订单库存记录不存在"),
ORDER_INVENTORY_STATUS_INVALID("1102", "订单库存状态非法"),
ORDER_INVENTORY_LOCK_PROCESSING("1103", "订单库存锁定处理中"),
ORDER_INVENTORY_LOCK_FAILED("1104", "订单库存锁定失败"),
ORDER_INVENTORY_ALREADY_COMPENSATED("1105", "订单库存已补偿");
```

保留原库存不足、活动限额不足错误码。

---

## 20. 目录改造清单

### 新增

```text
domain/orderinventory/model/aggregate/OrderInventory.java
domain/orderinventory/repository/OrderInventoryRepository.java
infrastructure/dao/OrderInventoryMapper.java
infrastructure/dao/po/OrderInventoryPO.java
infrastructure/adapter/repository/OrderInventoryRepositoryImpl.java
app/resources/mybatis/mapper/OrderInventoryMapper.xml
```

### 修改

```text
StockDomainService.java
StockDomainServiceImpl.java
InventoryApplicationService.java
IInventoryService.java
LockInventoryResponseDTO.java
MarkDeductionSuccessCommandDTO.java，可选改名
ConfirmInventoryCommandDTO.java
ReleaseInventoryCommandDTO.java
RefundInventoryCommandDTO.java
InventoryCommandConsumer.java
Constants.java
ResponseCode.java
```

### 废弃或删除

```text
InventoryDeduction.java
InventoryDeductionRepository.java
InventoryDeductionRepositoryImpl.java
InventoryDeductionMapper.java
InventoryDeductionPO.java
StockLog.java
StockLogRepository.java
StockLogRepositoryImpl.java
StockLogMapper.java
StockLogPO.java
```

如果担心一次删除影响大，可以先保留文件但从主流程移除。

---

## 21. 推荐落地顺序

### P0：新模型落地

```text
1. 新增 OrderInventory 聚合和状态常量。
2. 新增 OrderInventoryRepository 接口。
3. 新增 PO/Mapper/RepositoryImpl/XML。
```

### P0：核心流程替换

```text
1. lockInventory 改为写 OrderInventory LOCK_PROCESSING。
2. markDeductionSuccess 改为 bindOrderInventory。
3. confirm/release/refund 改为根据 orderId 查询 OrderInventory。
4. compensateGhostDeductions 改为 compensateGhostLocks。
```

### P1：API/DTO 收口

```text
1. LockInventoryResponseDTO 增加 orderInventoryId/status。
2. MarkDeductionSuccessCommandDTO 后续改名 BindOrderInventoryCommandDTO。
3. Confirm/Release/Refund DTO 弱化 skuId/activityId/quantity。
```

### P1：删除旧主流程依赖

```text
1. 删除 StockLog 主流程幂等逻辑。
2. 删除 InventoryDeduction 主流程逻辑。
3. 保留旧文件或后续统一删除。
```

### P2：审计日志，可选

```text
如果后续需要完整库存变动审计，再新增 InventoryOperationLog。
```

---

## 22. 验收标准

完成后应满足：

```text
1. 库存主流程只依赖 OrderInventory 表表达订单库存状态。
2. lockInventory 使用 requestId 幂等。
3. bindOrderInventory 使用 requestId 将 LOCK_PROCESSING 改为 LOCKED。
4. confirmInventory 根据 orderId 查询 OrderInventory，并将 LOCKED 改为 CONFIRMED。
5. releaseInventory 根据 orderId 查询 OrderInventory，并将 LOCKED 改为 RELEASED。
6. refundInventory 根据 orderId 查询 OrderInventory，并将 CONFIRMED 改为 REFUNDED。
7. 幽灵锁单补偿只扫描 LOCK_PROCESSING 超时记录。
8. confirm/release/refund 不再依赖外部传入 skuId/activityId/quantity。
9. StockLog 不再承担主流程幂等职责。
10. InventoryDeduction 不再承担主流程状态职责。
11. 项目编译通过。
```

---

## 23. 最终结论

库存服务 v2.0 的核心改造是：

```text
从“扣减表 + 行为流水表”改为“订单库存状态表”。
```

最终主模型：

```text
OrderInventory
```

最终主表：

```text
t_order_inventory
```

它承载：

```text
锁库存
绑定订单
确认库存
释放库存
退款库存
幽灵锁单补偿
```

这更符合当前项目“自营拼团电商、无购物车、一个订单一个 SKU”的业务定位。
