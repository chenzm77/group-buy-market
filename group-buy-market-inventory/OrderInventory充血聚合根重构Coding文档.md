# OrderInventory 充血聚合根重构 Coding 文档

## 1. 改造目标

当前库存服务 v2.0 的基础功能已经可以正常运行，但 `OrderInventory` 聚合根的充血方法还不够精准。

当前方法主要是：

```text
markLocked
markConfirmed
markReleased
markRefunded
markCompensated
markFailed
```

这些方法虽然封装了状态修改，但语义仍然偏向：

```text
将状态设置为某个值
```

更理想的 DDD 充血聚合根方法应该表达：

```text
一个具体业务动作在当前状态下能不能发生，发生后状态如何变化，重复发生如何幂等。
```

因此，本次改造目标是：

```text
1. 将 OrderInventory 的状态设置方法升级为业务动作方法。
2. 在聚合根内部封装幂等规则、前置状态校验、非法状态判断和状态流转。
3. 让 StockDomainServiceImpl 只负责编排 OrderInventory、StockRepository、ActivityQuotaRepository、OrderInventoryRepository。
4. 提供一个更精准的 DDD 充血聚合根样例。
```

---

## 2. 当前问题

当前 `OrderInventory` 方法类似：

```java
public void markConfirmed() {
    assertStatus(Constants.OrderInventoryStatus.LOCKED);
    this.status = Constants.OrderInventoryStatus.CONFIRMED;
    this.updateTime = Instant.now().getEpochSecond();
}
```

这类方法的问题是：

```text
1. 方法名偏技术状态，不是业务动作。
2. 幂等规则不完整。
3. DomainService 仍然需要在外部判断很多状态。
4. 业务语义不如 confirmAfterPaid / releaseAfterOrderClosed 清晰。
```

充血模型不是简单地把 setter 改名为 mark 方法。

真正的充血模型应该封装：

```text
当前业务动作是否允许执行
重复执行是否幂等返回
非法状态是否抛异常
执行成功后状态如何变化
```

---

## 3. 新版 OrderInventory 方法命名

建议将旧方法：

```text
markLocked
markConfirmed
markReleased
markRefunded
markCompensated
markFailed
```

调整为：

```text
bindOrder
confirmAfterPaid
releaseAfterOrderClosed
refundAfterRefundSuccess
compensateGhostLock
failLock
```

对应关系：

| 旧方法 | 新方法 | 业务语义 |
|---|---|---|
| markLocked | bindOrder | 订单创建成功后绑定 orderId |
| markConfirmed | confirmAfterPaid | 支付成功后确认库存 |
| markReleased | releaseAfterOrderClosed | 订单取消/超时后释放库存 |
| markRefunded | refundAfterRefundSuccess | 退款成功后退回库存 |
| markCompensated | compensateGhostLock | 幽灵锁单补偿 |
| markFailed | failLock | 锁库存失败 |

---

## 4. 聚合根方法设计原则

新版 `OrderInventory` 聚合根方法统一遵循：

```text
1. 方法名表达业务动作，而不是状态名。
2. 方法内部处理幂等。
3. 方法内部校验前置状态。
4. 方法内部处理非法状态。
5. 方法内部完成内存状态流转。
6. 方法返回 boolean 表示本次是否发生真实状态变化。
```

返回值含义：

```text
true：本次发生状态变化，DomainService 需要继续执行库存数量变更和状态持久化。
false：幂等命中或无需处理，DomainService 直接返回或跳过。
```

---

## 5. 新版 OrderInventory 样例代码

```java
package com.github.chenzm77.inventory.domain.orderinventory.model.aggregate;

import com.github.chenzm77.inventory.types.common.Constants;
import com.github.chenzm77.inventory.types.enums.ResponseCode;
import com.github.chenzm77.inventory.types.exception.AppException;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.time.Instant;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class OrderInventory implements Serializable {
    private static final long serialVersionUID = 1L;

    private Long id;
    private String requestId;
    private Long orderId;
    private Long skuId;
    private Long activityId;
    private Integer quantity;
    private String status;
    private Long createTime;
    private Long updateTime;

    public void createLockProcessing() {
        long now = now();
        this.createTime = now;
        this.updateTime = now;
        this.status = Constants.OrderInventoryStatus.LOCK_PROCESSING;
    }

    public boolean bindOrder(Long orderId) {
        if (orderId == null) {
            throw new AppException(ResponseCode.INVALID_PARAMETER.getCode(), "orderId不能为空");
        }

        if (isLocked()) {
            if (orderId.equals(this.orderId)) {
                return false;
            }
            throw invalidStatus("订单库存记录已绑定其他订单，当前orderId=" + this.orderId + " 请求orderId=" + orderId);
        }

        if (!isLockProcessing()) {
            throw invalidStatus("只有LOCK_PROCESSING状态才能绑定订单");
        }

        this.orderId = orderId;
        this.status = Constants.OrderInventoryStatus.LOCKED;
        this.updateTime = now();
        return true;
    }

    public boolean confirmAfterPaid() {
        if (isConfirmed()) {
            return false;
        }

        if (!isLocked()) {
            throw invalidStatus("只有LOCKED状态才能确认库存");
        }

        this.status = Constants.OrderInventoryStatus.CONFIRMED;
        this.updateTime = now();
        return true;
    }

    public boolean releaseAfterOrderClosed() {
        if (isReleased()) {
            return false;
        }

        if (isConfirmed()) {
            throw invalidStatus("已确认库存不能释放，应走退款流程");
        }

        if (!isLocked()) {
            throw invalidStatus("只有LOCKED状态才能释放库存");
        }

        this.status = Constants.OrderInventoryStatus.RELEASED;
        this.updateTime = now();
        return true;
    }

    public boolean refundAfterRefundSuccess(String refundId) {
        if (refundId == null || refundId.trim().isEmpty()) {
            throw new AppException(ResponseCode.INVALID_PARAMETER.getCode(), "refundId不能为空");
        }

        if (isRefunded()) {
            return false;
        }

        if (!isConfirmed()) {
            throw invalidStatus("只有CONFIRMED状态才能退回库存");
        }

        this.status = Constants.OrderInventoryStatus.REFUNDED;
        this.updateTime = now();
        return true;
    }

    public boolean compensateGhostLock(long timeoutSeconds) {
        if (isCompensated()) {
            return false;
        }

        if (!isLockProcessing()) {
            return false;
        }

        if (!isLockProcessingExpired(timeoutSeconds)) {
            return false;
        }

        this.status = Constants.OrderInventoryStatus.COMPENSATED;
        this.updateTime = now();
        return true;
    }

    public boolean failLock() {
        if (isFailed()) {
            return false;
        }

        if (!isLockProcessing()) {
            throw invalidStatus("只有LOCK_PROCESSING状态才能标记锁库存失败");
        }

        this.status = Constants.OrderInventoryStatus.FAILED;
        this.updateTime = now();
        return true;
    }

    public boolean isLockProcessing() {
        return Constants.OrderInventoryStatus.LOCK_PROCESSING.equals(this.status);
    }

    public boolean isLocked() {
        return Constants.OrderInventoryStatus.LOCKED.equals(this.status);
    }

    public boolean isConfirmed() {
        return Constants.OrderInventoryStatus.CONFIRMED.equals(this.status);
    }

    public boolean isReleased() {
        return Constants.OrderInventoryStatus.RELEASED.equals(this.status);
    }

    public boolean isRefunded() {
        return Constants.OrderInventoryStatus.REFUNDED.equals(this.status);
    }

    public boolean isCompensated() {
        return Constants.OrderInventoryStatus.COMPENSATED.equals(this.status);
    }

    public boolean isFailed() {
        return Constants.OrderInventoryStatus.FAILED.equals(this.status);
    }

    public boolean isLockSuccess() {
        return isLockProcessing() || isLocked() || isConfirmed();
    }

    public boolean isLockProcessingExpired(long timeoutSeconds) {
        if (!isLockProcessing() || this.createTime == null) {
            return false;
        }
        return now() - this.createTime > timeoutSeconds;
    }

    private AppException invalidStatus(String message) {
        return new AppException(ResponseCode.ORDER_INVENTORY_STATUS_INVALID.getCode(),
                message + "，当前状态=" + this.status);
    }

    private long now() {
        return Instant.now().getEpochSecond();
    }
}
```

---

## 6. Repository 接口建议

为了配合聚合根方法，`OrderInventoryRepository` 建议提供显式 CAS 方法。

```java
OrderInventory findByRequestId(String requestId);

OrderInventory findByOrderId(Long orderId);

void save(OrderInventory orderInventory);

int bindOrderCas(Long id, Long orderId, String expectedStatus, String targetStatus);

int updateStatusCas(Long id, String expectedStatus, String targetStatus);

List<OrderInventory> findLockProcessingTimeout(long timeoutSeconds);
```

重点：

```text
聚合根负责判断动作是否允许。
Repository 负责用 CAS 落实状态变化。
```

---

## 7. StockDomainService 使用方式

### 7.1 bindOrderInventory

```java
@Override
public void bindOrderInventory(String requestId, Long orderId) {
    OrderInventory oi = orderInventoryRepository.findByRequestId(requestId);
    if (oi == null) {
        throw new AppException(ResponseCode.ORDER_INVENTORY_NOT_FOUND.getCode(),
                "requestId=" + requestId + " 对应的订单库存记录不存在");
    }

    boolean changed = oi.bindOrder(orderId);
    if (!changed) {
        return;
    }

    int updated = orderInventoryRepository.bindOrderCas(
            oi.getId(),
            orderId,
            Constants.OrderInventoryStatus.LOCK_PROCESSING,
            Constants.OrderInventoryStatus.LOCKED
    );

    if (updated != 1) {
        throw new AppException(ResponseCode.ORDER_INVENTORY_STATUS_INVALID.getCode(),
                "绑定订单失败，id=" + oi.getId() + " status=" + oi.getStatus());
    }
}
```

---

### 7.2 confirmInventory

```java
@Override
public void confirmInventory(Long orderId) {
    OrderInventory oi = orderInventoryRepository.findByOrderId(orderId);
    if (oi == null) {
        throw new AppException(ResponseCode.ORDER_INVENTORY_NOT_FOUND.getCode(),
                "orderId=" + orderId + " 对应的订单库存记录不存在");
    }

    boolean changed = oi.confirmAfterPaid();
    if (!changed) {
        return;
    }

    int stockUpdated = stockRepository.confirmStock(oi.getSkuId(), oi.getQuantity());
    if (stockUpdated != 1) {
        throw new AppException(ResponseCode.STOCK_INSUFFICIENT.getCode(), "确认库存失败");
    }

    if (oi.getActivityId() != null) {
        int quotaUpdated = activityQuotaRepository.confirmQuota(
                oi.getActivityId(), oi.getSkuId(), oi.getQuantity());
        if (quotaUpdated != 1) {
            throw new AppException(ResponseCode.QUOTA_INSUFFICIENT.getCode(), "确认活动库存失败");
        }
    }

    int cas = orderInventoryRepository.updateStatusCas(
            oi.getId(),
            Constants.OrderInventoryStatus.LOCKED,
            Constants.OrderInventoryStatus.CONFIRMED
    );

    if (cas != 1) {
        throw new AppException(ResponseCode.ORDER_INVENTORY_STATUS_INVALID.getCode(),
                "confirmInventory CAS 失败 orderId=" + orderId + " status=" + oi.getStatus());
    }
}
```

---

### 7.3 releaseInventory

```java
@Override
public void releaseInventory(Long orderId) {
    OrderInventory oi = orderInventoryRepository.findByOrderId(orderId);
    if (oi == null) {
        return;
    }

    boolean changed = oi.releaseAfterOrderClosed();
    if (!changed) {
        return;
    }

    int stockUpdated = stockRepository.releaseStock(oi.getSkuId(), oi.getQuantity());
    if (stockUpdated != 1) {
        throw new AppException(ResponseCode.STOCK_INSUFFICIENT.getCode(), "释放库存失败");
    }

    if (oi.getActivityId() != null) {
        int quotaUpdated = activityQuotaRepository.releaseQuota(
                oi.getActivityId(), oi.getSkuId(), oi.getQuantity());
        if (quotaUpdated != 1) {
            throw new AppException(ResponseCode.QUOTA_INSUFFICIENT.getCode(), "释放活动库存失败");
        }
    }

    int cas = orderInventoryRepository.updateStatusCas(
            oi.getId(),
            Constants.OrderInventoryStatus.LOCKED,
            Constants.OrderInventoryStatus.RELEASED
    );

    if (cas != 1) {
        throw new AppException(ResponseCode.ORDER_INVENTORY_STATUS_INVALID.getCode(),
                "releaseInventory CAS 失败 orderId=" + orderId + " status=" + oi.getStatus());
    }
}
```

---

### 7.4 refundInventory

```java
@Override
public void refundInventory(String refundId, Long orderId) {
    OrderInventory oi = orderInventoryRepository.findByOrderId(orderId);
    if (oi == null) {
        throw new AppException(ResponseCode.ORDER_INVENTORY_NOT_FOUND.getCode(),
                "orderId=" + orderId + " 对应的订单库存记录不存在");
    }

    boolean changed = oi.refundAfterRefundSuccess(refundId);
    if (!changed) {
        return;
    }

    int stockUpdated = stockRepository.refundStock(oi.getSkuId(), oi.getQuantity());
    if (stockUpdated != 1) {
        throw new AppException(ResponseCode.STOCK_INSUFFICIENT.getCode(), "退回库存失败");
    }

    if (oi.getActivityId() != null) {
        int quotaUpdated = activityQuotaRepository.refundQuota(
                oi.getActivityId(), oi.getSkuId(), oi.getQuantity());
        if (quotaUpdated != 1) {
            throw new AppException(ResponseCode.QUOTA_INSUFFICIENT.getCode(), "退回活动库存失败");
        }
    }

    int cas = orderInventoryRepository.updateStatusCas(
            oi.getId(),
            Constants.OrderInventoryStatus.CONFIRMED,
            Constants.OrderInventoryStatus.REFUNDED
    );

    if (cas != 1) {
        throw new AppException(ResponseCode.ORDER_INVENTORY_STATUS_INVALID.getCode(),
                "refundInventory CAS 失败 orderId=" + orderId + " status=" + oi.getStatus());
    }
}
```

---

### 7.5 compensateGhostLocks

```java
@Override
public int compensateGhostLocks(long timeoutSeconds) {
    List<OrderInventory> ghostList = orderInventoryRepository.findLockProcessingTimeout(timeoutSeconds);
    int count = 0;

    for (OrderInventory oi : ghostList) {
        boolean changed = oi.compensateGhostLock(timeoutSeconds);
        if (!changed) {
            continue;
        }

        int stockUpdated = stockRepository.releaseStock(oi.getSkuId(), oi.getQuantity());
        if (stockUpdated != 1) {
            continue;
        }

        if (oi.getActivityId() != null) {
            int quotaUpdated = activityQuotaRepository.releaseQuota(
                    oi.getActivityId(), oi.getSkuId(), oi.getQuantity());
            if (quotaUpdated != 1) {
                continue;
            }
        }

        int cas = orderInventoryRepository.updateStatusCas(
                oi.getId(),
                Constants.OrderInventoryStatus.LOCK_PROCESSING,
                Constants.OrderInventoryStatus.COMPENSATED
        );

        if (cas == 1) {
            count++;
        }
    }

    return count;
}
```

---

### 7.6 lockInventory 中失败处理

锁库存失败时使用：

```java
oi.failLock();
```

样例：

```java
int updated = stockRepository.lockStock(skuId, quantity);
if (updated != 1) {
    oi.failLock();
    orderInventoryRepository.updateStatusCas(
            oi.getId(),
            Constants.OrderInventoryStatus.LOCK_PROCESSING,
            Constants.OrderInventoryStatus.FAILED
    );
    throw new AppException(ResponseCode.STOCK_INSUFFICIENT.getCode(), ResponseCode.STOCK_INSUFFICIENT.getInfo());
}
```

---

## 8. 职责边界

### 8.1 OrderInventory

负责：

```text
订单库存状态机
业务动作合法性
幂等判断
非法状态判断
内存状态流转
```

不负责：

```text
直接扣减 stock
直接扣减 activity quota
直接访问数据库
```

### 8.2 StockRepository / ActivityQuotaRepository

负责：

```text
库存资源计数器的数据库 CAS 操作
```

例如：

```text
lockStock
confirmStock
releaseStock
refundStock
lockQuota
confirmQuota
releaseQuota
refundQuota
```

### 8.3 OrderInventoryRepository

负责：

```text
OrderInventory 查询
OrderInventory 保存
OrderInventory 状态 CAS 持久化
```

### 8.4 StockDomainService

负责跨聚合编排：

```text
加载 OrderInventory
调用 OrderInventory 业务动作
调用 StockRepository 更新库存计数
调用 ActivityQuotaRepository 更新活动库存计数
调用 OrderInventoryRepository 落实状态变化
```

---

## 9. 最终效果

改造后，模型语义更清晰：

```text
OrderInventory 是状态机聚合根。
Stock / ActivityQuota 是资源计数器。
StockDomainService 是跨聚合领域服务。
Repository 方法是领域动作的数据库原子实现。
```

`OrderInventory` 不再只是：

```text
带 mark 方法的贫血对象
```

而是真正封装：

```text
业务动作 + 状态规则 + 幂等语义
```

---

## 10. 最终结论

这次不是功能性重构，而是 DDD 表达方式优化。

当前代码功能已经成立。

本设计用于让 `OrderInventory` 成为一个更精准的充血状态机聚合根：

```text
方法名表达业务动作
方法内部封装规则
方法返回是否状态变化
DomainService 负责跨聚合编排
Repository 负责 CAS 持久化
```

这能作为后续 `Order`、`GroupTeam`、`PaymentOrder`、`RefundOrder` 等状态机聚合根的设计样例。
