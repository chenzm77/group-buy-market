# DDD 实践中资源实体与状态机实体的建模区别

## 1. 核心结论

在 DDD 实践里，不是所有实体都适合写成强充血模型。

领域对象大致可以分成两类：

```text
1. 资源计数器型实体
2. 复杂状态机型实体
```

这两类对象的建模方式应该不同。

---

## 2. 资源计数器型实体

### 2.1 定义

资源计数器型实体指的是：

```text
核心职责是维护某种资源数量。
```

例如库存服务里的：

```text
Stock
ActivityQuota
```

它们的核心字段通常是：

```text
totalStock
availableStock
lockedStock
soldStock
```

或者：

```text
totalQuota
availableQuota
lockedQuota
usedQuota
```

### 2.2 特点

资源实体的特点是：

```text
1. 业务行为本质是数量增减。
2. 没有复杂生命周期。
3. 没有复杂状态流转。
4. 高并发下核心正确性依赖数据库原子更新。
5. 业务规则通常体现在 CAS SQL 条件里。
```

例如锁库存：

```text
available_stock - quantity
locked_stock + quantity
```

它真正关键的规则是：

```text
available_stock >= quantity
```

这个规则必须落在数据库原子更新里。

---

## 3. 为什么资源实体不适合强行充血

如果写成：

```java
Stock stock = stockRepository.findBySkuId(skuId);
stock.lock(quantity);
stockRepository.save(stock);
```

看起来很 DDD，但在高并发库存场景下并不理想。

因为两个线程可能同时读到：

```text
availableStock = 10
```

然后分别扣减，导致并发覆盖或超卖风险。

库存真正应该依赖：

```sql
UPDATE stock
SET available_stock = available_stock - #{quantity},
    locked_stock = locked_stock + #{quantity}
WHERE sku_id = #{skuId}
  AND available_stock >= #{quantity}
```

所以对资源实体来说，最重要的领域行为反而应该暴露在 Repository 端口上：

```java
int lockStock(Long skuId, Integer quantity);
int confirmStock(Long skuId, Integer quantity);
int releaseStock(Long skuId, Integer quantity);
int refundStock(Long skuId, Integer quantity);
```

这些方法不是普通 CRUD，而是领域动作的原子化实现。

---

## 4. 资源实体推荐写法

资源实体可以保留为较薄的实体：

```java
public class Stock {
    private Long skuId;
    private Integer totalStock;
    private Integer availableStock;
    private Integer lockedStock;
    private Integer soldStock;

    public boolean hasAvailable(Integer quantity) {
        return availableStock != null && quantity != null && availableStock >= quantity;
    }
}
```

主流程由 DomainService 调 Repository 领域动作：

```java
public void lockInventory(Long skuId, Integer quantity) {
    int updated = stockRepository.lockStock(skuId, quantity);
    if (updated != 1) {
        throw new AppException(ResponseCode.STOCK_INSUFFICIENT.getCode(), ResponseCode.STOCK_INSUFFICIENT.getInfo());
    }
}
```

这种写法在库存场景里更合理。

---

## 5. 复杂状态机型实体

### 5.1 定义

复杂状态机型实体指的是：

```text
自身有明确生命周期、状态流转和业务规则的实体。
```

例如库存服务里的：

```text
OrderInventory
```

它的状态包括：

```text
LOCK_PROCESSING
LOCKED
CONFIRMED
RELEASED
REFUNDED
COMPENSATED
FAILED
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

## 6. 为什么状态机实体适合充血模型

状态机实体的业务复杂度不在数据库增删改查，而在：

```text
当前状态能不能执行这个动作
执行动作后状态如何变化
哪些状态是终态
重复调用是否幂等
非法状态是否要抛异常
```

这些规则应该封装在实体内部。

例如：

```java
public void markConfirmed() {
    if (isConfirmed()) {
        return;
    }
    if (!isLocked()) {
        throw new AppException(ResponseCode.ORDER_INVENTORY_STATUS_INVALID.getCode(),
                ResponseCode.ORDER_INVENTORY_STATUS_INVALID.getInfo());
    }
    this.status = Constants.OrderInventoryStatus.CONFIRMED;
    this.updateTime = Instant.now().getEpochSecond();
}
```

这样 DomainService 不需要知道完整状态规则。

DomainService 只表达业务流程：

```java
OrderInventory orderInventory = orderInventoryRepository.findByOrderId(orderId);
orderInventory.markConfirmed();
stockRepository.confirmStock(orderInventory.getSkuId(), orderInventory.getQuantity());
orderInventoryRepository.updateStatus(orderInventory.getId(), orderInventory.getStatus());
```

---

## 7. 两类对象的核心区别

| 类型 | 典型对象 | 核心复杂度 | 推荐建模方式 |
|---|---|---|---|
| 资源计数器型实体 | Stock / ActivityQuota | 高并发数量变更、CAS 条件 | 薄实体 + Repository 领域动作 |
| 状态机型实体 | OrderInventory / Order / GroupTeam | 生命周期、状态流转、业务规则 | 充血实体 + Repository 持久化 |

---

## 8. 判断一个实体该不该充血

可以问几个问题：

### 8.1 它有没有复杂状态流转？

如果有，适合充血。

例如：

```text
OrderInventory
Order
GroupTeam
PaymentOrder
RefundOrder
```

### 8.2 它的核心行为是不是只是数量增减？

如果是，不必强行充血。

例如：

```text
Stock
ActivityQuota
账户余额
积分余额
优惠券库存
```

### 8.3 它的正确性是否依赖数据库原子更新？

如果是，Repository 领域动作更关键。

例如：

```text
lockStock
releaseStock
confirmStock
```

### 8.4 它是否有需要隐藏在对象内部的业务规则？

如果有，应该充血。

例如：

```text
订单不能从已退款变成已支付
团已成团后不能再超时关闭
库存记录已释放后不能再确认扣减
```

---

## 9. 不要教条理解 DDD

DDD 的目标不是强迫所有对象都写成：

```text
加载实体 → 调实体方法 → 保存实体
```

DDD 的目标是：

```text
让业务规则表达清楚，让模型符合业务真实复杂度。
```

对于资源型实体，直接通过 Repository 暴露领域动作并执行 CAS，是更符合业务本质的写法。

对于状态机型实体，把状态判断和状态流转封装在对象内部，是更符合业务本质的写法。

---

## 10. 本项目库存服务中的落地规则

### 10.1 Stock

定位：

```text
库存资源计数器实体
```

推荐：

```text
薄实体
Repository 提供 lockStock / confirmStock / releaseStock / refundStock
DomainService 直接调用 Repository 原子方法
```

### 10.2 ActivityQuota

定位：

```text
活动库存资源计数器实体
```

推荐：

```text
薄实体
Repository 提供 lockQuota / confirmQuota / releaseQuota / refundQuota
DomainService 直接调用 Repository 原子方法
```

### 10.3 OrderInventory

定位：

```text
订单库存状态机聚合根
```

推荐：

```text
充血实体
封装 markLocked / markConfirmed / markReleased / markRefunded / markCompensated
DomainService 调用实体方法后，通过 Repository 持久化状态
```

---

## 11. 最终结论

资源实体和状态机实体在 DDD 实践中不应该用同一种写法。

资源实体：

```text
业务规则主要是数量约束和并发条件。
核心实现依赖数据库 CAS。
适合薄实体 + Repository 领域动作。
```

状态机实体：

```text
业务规则主要是生命周期和状态流转。
核心规则应该封装在对象内部。
适合充血实体 + Repository 持久化。
```

因此，本项目库存服务中：

```text
Stock / ActivityQuota 不必强行充血。
OrderInventory 应该作为充血状态机聚合根。
```

这不是违反 DDD，而是更务实、更贴合业务特性的 DDD 实践。
