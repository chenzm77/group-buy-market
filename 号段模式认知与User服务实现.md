# 号段模式：从数据库批量取号到双 Buffer 发号的完整认知

## 1. 为什么会有这份笔记？

一开始，我只是想给项目找一个统一的主键生成方案。

数据库自增很简单，Snowflake 性能很高，UUID 又几乎不需要协调。它们看起来各有优势，但真正落到当前项目时，我关心的已经不是“谁的理论性能最高”，而是：

```text
哪一种方案的风险，是我能够理解并治理的？
```

Snowflake 的生成过程完全在本地，性能确实很高，但它把唯一性建立在两个前提上：

```text
每个节点的机器编号必须唯一
机器时间不能出现无法处理的回拨
```

这两个前提并不是写完一个工具类就自然成立的。它们需要节点编号分配、时钟同步、回拨处理和运维治理共同保证。

对于当前这个个人项目，我不需要追求理论上的极限发号性能。相比治理机器时钟，我更熟悉也更信任 MySQL 的事务、行锁和原子更新。

所以最终的思路变成了：

> 不让每个节点自己“计算”一个全局唯一 ID，而是让数据库一次批量划出一段绝不重复的 ID 区间，节点再从内存中逐个发放。

这就是号段模式。

这份笔记不是号段模式的完整工业实现手册，而是对当前 User 服务实现的认知梳理：数据库到底负责什么，内存到底负责什么，CAS、行锁和双 Buffer 又分别解决了什么问题。

---

## 2. 号段模式的核心：把一次数据库访问摊薄到很多个 ID 上

如果每生成一个 ID 都去数据库申请一次，那么数据库始终处在发号链路上：

```text
申请一个 ID
→ 访问数据库
→ 返回一个 ID
```

号段模式只是把“一次申请一个”改成了“一次申请一批”：

```text
申请一个号段
→ 数据库划出 [1, 1000]
→ 当前节点在内存中依次发放 1~1000
→ 用完后再申请 [1001, 2000]
```

假设步长 `step=1000`，那么 1000 次业务发号只需要一次数据库事务。

绝大多数请求走的实际路径是：

```text
读取内存中的当前号段
→ AtomicLong CAS
→ 返回 ID
```

数据库只负责划分互不重叠的区间，不负责逐个发号。

这带来了一个重要的职责分工：

| 层级 | 负责解决的问题 |
|---|---|
| MySQL | 不同服务实例拿到的号段不能重叠 |
| SegmentBuffer | 同一个实例不能重复加载或错误切换号段 |
| Segment + AtomicLong | 同一个号段里的 ID 不能被两个线程重复拿走 |

关键认知：

> 号段模式不是靠某一个锁完成全部工作，而是三层并发控制共同形成闭环。

---

## 3. 数据库中的 max_id 到底表示什么？

User 服务维护了一张自己的号段表：

```sql
CREATE TABLE IF NOT EXISTS t_id_segment (
    biz_tag VARCHAR(64) NOT NULL COMMENT 'ID业务标识',
    max_id BIGINT NOT NULL DEFAULT 0 COMMENT '已经分配的最大号段边界',
    step INT NOT NULL DEFAULT 1000 COMMENT '每次申请的号段长度',
    update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
        ON UPDATE CURRENT_TIMESTAMP COMMENT '最后分配时间',
    PRIMARY KEY (biz_tag)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='User服务ID号段表';
```

当前有两个 `bizTag`：

```text
user       → 为 t_user.id 发号
address    → 为 t_address.id 发号
```

这里最容易误解的是 `max_id`。

它不是“当前业务表中实际插入的最大 ID”，而是：

> 数据库已经承诺分配出去的最大边界。

假设数据库当前记录为：

```text
biz_tag = user
max_id  = 4000
step    = 1000
```

某个节点申请新号段时，数据库把 `max_id` 从 `4000` 推进到 `5000`，这个节点得到：

```text
[4001, 5000]
```

如果节点拿到这段后只用到 `4500` 就宕机，剩余的 `4501~5000` 会被直接浪费。

数据库中的 `max_id` 已经提交为 `5000`，下一个节点只会从 `5001` 开始申请，不会回头复用旧区间。

这说明号段模式从一开始就接受一件事：

```text
ID 可以不连续，但绝不能重复。
```

### 3.1 为什么每个业务类型需要一条记录？

User 和 Address 是两类独立主键，因此拥有两条独立序列：

```text
user
address
```

所以完全允许：

```text
userId    = 1001
addressId = 1001
```

它们属于不同表，不存在冲突。

代码通过 `SegmentBizTag` 统一保存标签，避免到处散落容易拼错的字符串。

初始化 SQL 会读取原有业务表最大 ID：

```sql
INSERT IGNORE INTO t_id_segment (biz_tag, max_id, step)
SELECT 'user', COALESCE(MAX(id), 0), 1000 FROM t_user;

INSERT IGNORE INTO t_id_segment (biz_tag, max_id, step)
SELECT 'address', COALESCE(MAX(id), 0), 1000 FROM t_address;
```

假设旧数据最大的 `userId` 是 `823`，第一次申请就会得到：

```text
[824, 1823]
```

`INSERT IGNORE` 只负责首次初始化。记录已经存在时，它不会覆盖已经推进的号段边界。

---

## 4. 数据库如何安全地分配一个号段？

号段申请由 `SegmentAllocator` 完成。

完整事务可以压缩成四步：

```text
开启独立短事务
→ SELECT ... FOR UPDATE 锁住当前 bizTag
→ 把 max_id 向前推进一个 step
→ 提交事务并释放行锁
```

查询语句：

```sql
SELECT biz_tag, max_id, step, update_time
FROM t_id_segment
WHERE biz_tag = #{bizTag}
FOR UPDATE;
```

更新语句：

```sql
UPDATE t_id_segment
SET max_id = #{newMaxId}, update_time = NOW()
WHERE biz_tag = #{bizTag}
  AND max_id = #{oldMaxId};
```

### 4.1 两个节点同时申请会发生什么？

假设当前：

```text
user | max_id=4000 | step=1000
```

节点 A 和节点 B 同时申请：

```text
节点 A：SELECT ... FOR UPDATE，锁住 user 记录，读到 4000
节点 B：也执行 SELECT ... FOR UPDATE，但被行锁阻塞

节点 A：把 max_id 更新为 5000
节点 A：提交事务，获得 [4001,5000]

节点 B：行锁解除后才真正读取记录
节点 B：读到最新值 5000，而不是旧值 4000
节点 B：把 max_id 更新为 6000
节点 B：提交事务，获得 [5001,6000]
```

这里不会出现两个节点同时获得 `[4001,5000]`。

`SELECT ... FOR UPDATE` 属于当前读，并对目标记录加排他锁。后来的申请者必须等待前一个事务提交，随后读取最新版本。

需要注意：普通快照 `SELECT` 通常仍可通过 MVCC 读取历史版本。被阻塞的是对这条记录的加锁读取和修改。

### 4.2 为什么 UPDATE 还要带 oldMaxId？

既然已经有行锁，下面的条件在正常竞争中一般不会失败：

```sql
AND max_id = #{oldMaxId}
```

它是一层额外防御。

如果事务边界失效、记录被异常修改，或者未来有人改变查询方式，更新行数就不会等于 1。此时程序直接失败，不把来源不确定的区间交给业务。

所以当前模型是：

```text
悲观行锁负责正常并发排队
oldMaxId 条件负责发现异常状态
```

---

## 5. 为什么号段申请必须使用独立事务？

`SegmentAllocator.allocate()` 使用：

```java
@Transactional(propagation = Propagation.REQUIRES_NEW)
```

每次号段申请都在独立短事务中完成。

假设号段申请跟随创建用户的业务事务：

```text
推进号段边界
→ 取得 userId
→ 插入用户
→ 后续业务失败
→ 整个事务回滚
```

如果号段边界也回滚，而这个 ID 已经被日志、消息或其他代码观察到，后续节点就可能重新申请并复用它。

独立事务表达的是：

> 数据库一旦承诺某个号段已经分配，这个决定就不能跟随业务事务回滚。

因此会产生空洞：

```text
申请了 ID 1001
业务插入失败
1001 永久不用
```

但不会产生重复。

号段模式选择的是：

```text
允许浪费，拒绝复用。
```

---

## 6. Segment：一个已经装入内存的 ID 区间

数据库成功分配 `[4001,5000]` 后，代码会创建一个 `Segment`：

```text
cursor = 4001
maxId  = 5000
```

其中：

```text
cursor  表示下一个尚未被占用的 ID
maxId   表示当前号段允许发放的最大 ID
```

`Segment` 的职责非常单纯：

```text
在内存中并发安全地发放当前号段里的 ID
```

它不知道数据库，不知道 MyBatis，也不知道 UserRepository。它只认识一个起点、一个终点和一个原子游标。

### 6.1 nextId 里的 while + CAS

核心代码：

```java
while (true) {
    long candidate = cursor.get();
    if (candidate > maxId) {
        return EXHAUSTED;
    }
    if (cursor.compareAndSet(candidate, candidate + 1)) {
        return candidate;
    }
}
```

这个过程可以拆成三句话：

```text
先看一眼下一个候选 ID 是谁
确认它还没有超过号段上界
尝试把游标从 candidate 推进到 candidate + 1
```

CAS 成功，意味着当前线程成功占用了 `candidate`。

假设 `cursor=4001`，10 个线程同时执行 `cursor.get()`，它们确实可能全部读到 `4001`。

随后 10 个线程一起执行：

```java
cursor.compareAndSet(4001, 4002)
```

只有一个线程能够成功：

```text
线程 A：cursor 仍为 4001，CAS 成功，获得 4001
线程 B：cursor 已变成 4002，CAS 失败
线程 C：cursor 已变成 4002，CAS 失败
...
```

失败线程重新进入 `while`，读取后续值继续竞争。

关键认知：

> CAS 不是为了让多个线程不能读取同一个值，而是保证它们即使读到同一个值，也只有一个线程能成功改变它。

### 6.2 为什么不用 getAndIncrement？

下面的代码也不会产生重复：

```java
long candidate = cursor.getAndIncrement();
return candidate <= maxId ? candidate : EXHAUSTED;
```

但号段耗尽后，每次调用仍会继续推进游标：

```text
maxId = 5000
第一次超限：取得 5001，cursor 变成 5002
第二次超限：取得 5002，cursor 变成 5003
```

当前 CAS 实现属于“有条件的原子自增”：

```text
候选值没有超限  → 才推进并占用
候选值已经超限  → 返回 EXHAUSTED，不再修改 cursor
```

因此旧号段稳定停在 `maxId + 1`。

---

## 7. 为什么单 Buffer 还不够？

只有一个当前号段时，流程是：

```text
正常从内存发号
→ 当前号段耗尽
→ 业务线程访问数据库申请下一段
→ 等待数据库事务完成
→ 继续发号
```

唯一性没有问题，但每次换段时，请求线程都会承担一次数据库延迟。

如果 100 个线程同时发现号段耗尽：

```text
第一个线程负责申请
其他线程在本地锁上等待
申请完成后大家才能继续
```

号段较大时，这种阻塞并不频繁，但它仍会在号段边界制造一次延迟尖峰。

双 Buffer 的目标不是修复唯一性，而是：

> 在当前号段还没用完时，提前把下一段准备好，把数据库访问从业务线程的关键路径上移开。

---

## 8. 双 Buffer 到底是哪两个 Buffer？

每个 `bizTag` 对应一个 `SegmentBuffer`：

```java
volatile Segment current;
volatile CompletableFuture<Segment> next;
final Object switchLock;
```

它们分别表示：

```text
current     当前正在消费的号段
next        下一号段的异步申请结果
switchLock  当前 JVM 内负责初始化、预取和切换的锁
```

`next` 不是直接保存一个 `Segment`，而是一个：

```java
CompletableFuture<Segment>
```

因为下一段可能处于两种状态：

```text
数据库正在申请中
数据库已经申请完成
```

Future 可以同时表示这两种状态。

所以所谓双 Buffer，更准确地说是：

```text
一个正在消费的 current
+
一个正在准备或已经准备好的 next
```

---

## 9. 为什么在消费 80% 时开始预取？

当前实现定义：

```java
PREFETCH_REMAINING_PERCENT = 20;
```

也就是：

```text
当前号段已经消费约 80%
当前号段还剩约 20%
→ 开始异步申请下一段
```

以 `[1,1000]` 为例：

```text
总容量             1000
预取阈值           200
发出 800 后 cursor 变成 801
剩余数量           1000 - 801 + 1 = 200
触发异步预取
```

这里预留的 200 个 ID 相当于数据库申请的缓冲时间。

业务线程继续发放：

```text
801, 802, 803 ...
```

后台线程同时申请：

```text
[1001,2000]
```

正常情况下，当前段尚未耗尽，下一段就已经准备完成。

80% 不是数学上的唯一正确值，只是当前实现采用的简单经验阈值。它的目的很明确：既不要太早占用大量未消费号段，也不要太晚申请导致业务线程等待。

---

## 10. 异步预取为什么不会重复申请？

进入剩余 20% 后，每个业务线程发号时都会经过预取判断。

如果 100 个线程同时进入这段逻辑，不能让它们提交 100 个数据库任务。

代码先做一次快速检查：

```java
if (buffer.next != null) {
    return;
}
```

发现已经有人负责预取，就直接返回。

当 `next` 仍为空时，线程进入 `switchLock`，然后再次检查：

```text
current 是否还是刚才看到的号段
next 是否仍然为空
current 是否确实进入预取区间
```

只有全部成立，才提交异步任务：

```java
CompletableFuture.supplyAsync(
    () -> segmentAllocator.allocate(bizTag),
    prefetchExecutor
);
```

第一个线程设置 `next` 后，其他线程会看到它已经非空，不再重复申请。

`user` 与 `address` 各自拥有独立 `SegmentBuffer` 和 `switchLock`，因此它们可以同时申请，不会被一把全局锁串行化。

---

## 11. 当前号段耗尽后如何切换？

当 `Segment.nextId()` 返回 `EXHAUSTED`，生成器进入切换流程：

```text
获取当前 bizTag 的 switchLock
→ 检查 current 是否已经被其他线程切换
→ 取得 next 对应的 Segment
→ 把它安装为新的 current
→ 清空 next
→ 重新进入发号循环
```

这里有一个重要的二次检查：

```java
if (buffer.current != exhaustedCurrent) {
    return;
}
```

假设 100 个线程同时发现旧号段耗尽：

```text
线程 A 先获得 switchLock，完成 current = next
线程 B 随后获得 switchLock
线程 B 发现 current 已经不是自己看到的旧号段
线程 B 直接返回，不再重复切换
```

回到外层 `while` 后，线程 B 会读取新的 `current` 并正常取号。

完整时序：

```mermaid
sequenceDiagram
    participant T as 业务线程
    participant G as SegmentIdGenerator
    participant C as current
    participant P as 预取线程
    participant DB as MySQL

    T->>G: nextId(user)
    G->>C: CAS 获取 ID
    C-->>G: 返回 800
    G->>P: 异步预取下一段
    P->>DB: SELECT FOR UPDATE + UPDATE
    DB-->>P: [1001,2000]
    P-->>G: next Future 完成
    G-->>T: 返回 800

    Note over T,C: 业务线程继续消费 801~1000

    T->>G: 再次 nextId
    C-->>G: EXHAUSTED
    G->>G: current = next, next = null
    G->>G: 从新 current 获取 1001
    G-->>T: 返回 1001
```

### 11.1 如果预取还没完成呢？

双 Buffer 能隐藏数据库延迟，但不能让数据库延迟消失。

如果当前段已经耗尽，而异步申请还没结束，切换线程会执行：

```java
nextFuture.join();
```

业务线程需要等待下一段申请完成。

所以双 Buffer 的准确作用是：

```text
给数据库申请预留一段并行执行时间
```

而不是保证业务线程永远不等待。

如果剩余 20% 的消费时间足以覆盖一次数据库事务，切换就是无感的；如果覆盖不了，边界处仍会短暂等待。

---

## 12. 数据库暂时不可用时怎么办？

假设当前段是 `[1,1000]`：

```text
发到 800 时启动异步预取
→ 数据库暂时不可用
→ 异步任务失败
```

这不会立即影响当前段：

```text
801~1000 仍然可以正常发放
```

当前段耗尽后，切换线程读取 Future，发现预取失败：

```text
记录 warn
→ 放弃失败的 next
→ 在当前线程同步申请一次新号段
```

如果数据库已经恢复，同步申请成功，系统继续发号。

如果同步申请仍然失败，异常向业务调用方传播，新增用户或地址失败。

系统不会降级成：

```text
System.currentTimeMillis()
本地 AtomicLong
随机 long
重复使用旧号段
```

因为这些临时方案无法继续保证多节点唯一性。

当前失败策略是：

> 缓存能够支撑时继续服务；缓存耗尽且数据库仍不可用时停止发号，绝不生成不可靠 ID。

这个结果类似熔断，但当前代码没有单独维护熔断状态，只是由号段耗尽和数据库异常自然阻止新 ID 生成。

---

## 13. 三层并发控制终于形成闭环

现在可以完整回答“这个实现为什么不会重复发号”。

### 第一层：AtomicLong CAS

解决：

```text
同一个 JVM
同一个 Segment
多个业务线程
```

保证同一个 ID 只有一个线程能成功占用。

### 第二层：switchLock

解决：

```text
同一个 JVM
同一个 bizTag
多个线程同时初始化、预取或切换
```

保证：

```text
current 只初始化一次
next 只申请一次
耗尽时只切换一次
```

### 第三层：MySQL 行锁

解决：

```text
多个 User 服务实例
同时申请同一个 bizTag
```

保证数据库边界串行推进，不同节点得到互不重叠的区间。

三层关系可以概括为：

```text
CAS 管号段内部
switchLock 管单实例 Buffer
MySQL 行锁管多实例号段分配
```

---

## 14. User 和 Address 是怎样接入的？

UserRepository 在实体没有 ID 时调用：

```java
userEntity.setId(
    segmentIdGenerator.nextId(SegmentBizTag.USER)
);
```

AddressRepository 同理：

```java
addressEntity.setId(
    segmentIdGenerator.nextId(SegmentBizTag.ADDRESS)
);
```

随后 MyBatis 显式插入生成好的 ID：

```sql
INSERT INTO t_user (id, ...)
VALUES (#{id}, ...);
```

```sql
INSERT INTO t_address (id, ...)
VALUES (#{id}, ...);
```

两个表的主键都是 `BIGINT`，不依赖 `AUTO_INCREMENT`，Mapper 也不使用 `useGeneratedKeys`。

从业务层看，保存流程没有改变：

```text
实体没有 ID
→ Infrastructure 生成 ID
→ Mapper 插入数据库
```

变化只发生在 Infrastructure 内部：ID 来源从 Snowflake 变成了号段生成器。

---

## 15. 当前测试验证了什么？

现有 `SegmentIdGeneratorTest` 不连接 MySQL，只验证内存号段逻辑。

### 15.1 并发发号不重复

16 个线程并发从 `[1,1000]` 获取 1000 个 ID：

```text
最终集合大小必须为 1000
继续获取必须返回 EXHAUSTED
```

它验证了 `Segment.nextId()` 的 CAS 正确性。

### 15.2 消费 80% 后预取并切换

测试使用长度为 10 的小号段：

```text
当前段 [1,10]
发到 8 时触发预取 [11,20]
继续返回 9、10
随后返回 11、12
```

整个过程中分配器只调用两次：一次初始化，一次预取。

### 15.3 预取失败后同步补段

测试让第二次异步申请故意失败：

```text
第一次申请 [1,10] 成功
第二次异步预取失败
当前段继续发完
第三次同步申请 [11,20] 成功
```

测试结果：

```text
Tests run: 3
Failures: 0
Errors: 0
```

当前没有真实 MySQL 集成测试，因此数据库事务与跨实例行锁尚未在本地集群中实测。

---

## 16. 当前实现保证什么，不保证什么？

### 保证的事情

在 DDL 正确、InnoDB 事务正常生效的前提下，当前实现保证：

```text
同一个 bizTag 的号段不会跨节点重叠
同一个 Segment 中的 ID 不会被重复发放
同一实例不会重复预取或重复切换下一段
异步预取失败不会污染当前段
数据库不可用时不会降级生成不可靠 ID
```

### 不保证的事情

当前实现不保证：

```text
ID 连续无空洞
ID 顺序等于业务事务提交顺序
不同 bizTag 之间 ID 不重复
数据库长期不可用时仍能无限发号
每次切换都绝对没有等待
```

这些不是实现漏洞，而是当前方案主动接受的边界。

---

## 17. 一次完整运行过程

数据库初始状态：

```text
user | max_id=0 | step=1000
```

### 第一次创建用户

```text
1. user Buffer 尚不存在，创建空 Buffer
2. current 为空，进入初始化
3. 数据库把 max_id 从 0 更新到 1000
4. 当前节点获得 [1,1000]
5. Segment CAS 发出 1
6. t_user 插入 id=1
```

### 发到第 800 个用户

```text
1. 发出 800 后，cursor=801
2. 当前段还剩 200 个 ID
3. 达到剩余 20% 阈值
4. 后台线程开始申请下一段
5. 数据库把 max_id 从 1000 更新到 2000
6. next Future 保存 [1001,2000]
7. 业务线程继续发放 801~1000
```

### 当前段耗尽

```text
1. current.nextId 返回 EXHAUSTED
2. 一个线程获得 switchLock
3. 从 next Future 取得 [1001,2000]
4. current 指向新号段
5. next 清空
6. 外层 while 再次取号
7. 返回 1001
```

### 第二个 User 节点同时启动

```text
1. 第二个节点也申请 user 号段
2. 数据库当前 max_id 已是 2000
3. 数据库把它更新为 3000
4. 第二个节点获得 [2001,3000]
```

此时：

```text
节点 A 在内存中消费 [1001,2000]
节点 B 在内存中消费 [2001,3000]
```

两边可以并行发号，不再访问数据库，直到各自进入下一次预取区间。

---

## 18. 认知转变总结

| 之前容易形成的认知 | 现在更准确的认知 |
|---|---|
| 号段模式就是数据库一次返回很多 ID | 数据库只推进边界，具体 ID 是节点在内存中发放的 |
| 有 AtomicLong 就解决了所有并发 | AtomicLong 只解决单个号段内部的线程竞争 |
| 本地加一把锁就不会重复 | 本地锁管不了其他 JVM，跨节点唯一性依靠 MySQL 行锁 |
| `max_id` 是业务表当前最大主键 | `max_id` 是数据库已经承诺分配出去的最大边界 |
| 双 Buffer 用来保证唯一性 | 单 Buffer 已经唯一，双 Buffer 是为了隐藏换段时的数据库延迟 |
| 异步预取后业务线程永远不会等待 | 预取只提供缓冲时间，数据库太慢时耗尽边界仍可能等待 |
| ID 没用完应该回收 | 已分配号段绝不能回收，宁可有空洞也不能重复 |
| 数据库故障时应该找个临时算法顶上 | 无法保证唯一性的降级比停止发号更危险 |

---

## 19. 一句话总结

这套号段模式的本质不是“用数据库生成每一个 ID”，而是：

> MySQL 用短事务和行锁为不同节点划分互不重叠的 ID 区间，节点再用 AtomicLong CAS 从内存中逐个发号，并通过 current/next 双 Buffer 提前准备下一段，从而同时获得全局唯一性、本地高性能和可理解的故障边界。
