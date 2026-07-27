# GroupBuy Service v2.0 修改意见

## 1. v2.0 总目标

拼团服务 v2.0 的核心目标是梳理同步 RPC、异步 MQ、活动动态统计读模型、可参团 team ZSet 之间的边界。

最终方向：

```text
1. occupyTeamSeat 保留同步 RPC。
2. bindOrder 保留同步 RPC。
3. memberPaid / cancelMember / refundMember / closeTimeoutTeam 改为 MQ 异步消费。
4. serveForShopDetail 改为读取 activity_stats 表 + Redis ZSet top10。
5. 新增 group_buy_activity_stats 活动动态统计表。
6. activity_stats 和 ZSet 均由拼团领域事件驱动更新。
7. group_buy_team / group_buy_team_member 仍是事实源。
```

---

## 2. 接口边界结论

### 2.1 同步 RPC 接口

保留：

```java
ShopDetailGroupResponseDTO serveForShopDetail(ShopDetailGroupRequestDTO request);

OccupyTeamSeatResponseDTO occupyTeamSeat(OccupyTeamSeatCommandDTO request);

void bindOrder(BindGroupOrderCommandDTO request);
```

原因：

```text
serveForShopDetail：商品详情页需要同步拿展示数据。
occupyTeamSeat：订单创建前必须知道是否抢团位成功。
bindOrder：订单创建后需要尽快绑定 orderId，避免后续取消/支付事件到达时找不到 orderId。
```

### 2.2 异步 MQ 命令

以下接口从 RPC 契约中移除，改为 MQ consumer：

```java
void memberPaid(GroupMemberPaidCommandDTO request);
void cancelMember(CancelGroupMemberCommandDTO request);
void refundMember(RefundGroupMemberCommandDTO request);
void closeTimeoutTeam(CloseTimeoutTeamCommandDTO request);
```

原因：

```text
这些属于状态通知类通信，不要求上游同步等待处理结果。
用 MQ 可以削峰、解耦，并通过事务消息/outbox 保证最终一定发生。
```

---

## 3. IGroupBuyService v2.0 契约

最终建议：

```java
public interface IGroupBuyService {

    ShopDetailGroupResponseDTO serveForShopDetail(ShopDetailGroupRequestDTO request);

    OccupyTeamSeatResponseDTO occupyTeamSeat(OccupyTeamSeatCommandDTO request);

    void bindOrder(BindGroupOrderCommandDTO request);
}
```

---

## 4. serveForShopDetail 改造

### 4.1 当前问题

当前 `serveForShopDetail`：

```text
1. 每次通过 teamRepository.getActivityGroupStats(activityId) 计算统计信息。
2. 从 Redis ZSet 获取 top10 teamId。
3. 再查 group_buy_team 返回 topWaitingTeams。
```

统计信息不应每次通过复杂 SQL 实时算。

### 4.2 v2.0 目标

改为：

```text
1. 查 group_buy_activity_stats 表获取活动动态统计。
2. 从 Redis ZSet 获取 top10 可参团 teamId。
3. 批量查 group_buy_team 组装 topWaitingTeams。
```

### 4.3 返回字段建议

`ShopDetailGroupResponseDTO` 建议改为：

```java
public class ShopDetailGroupResponseDTO implements Serializable {
    private Long activityId;
    private Long spuId;
    private Integer successTeamCount;
    private Integer activeTeamCount;
    private Integer successMemberCount;
    private Integer joinedMemberCount;
    private List<TeamDTO> topWaitingTeams;
}
```

字段含义：

```text
successTeamCount：已成团数量
activeTeamCount：在拼 team 数量
successMemberCount：已拼成人数
joinedMemberCount：累计参与人数，可选展示
```

删除或弱化：

```text
waitingPeopleCount
```

因为商品详情页更需要的是“在拼 team 数量”，不是 top10 剩余人数求和。

---

## 5. 新增活动动态统计表

新增：

```sql
CREATE TABLE group_buy_activity_stats (
    id BIGINT PRIMARY KEY,
    activity_id BIGINT NOT NULL,
    spu_id BIGINT DEFAULT NULL,

    success_team_count INT NOT NULL DEFAULT 0,
    active_team_count INT NOT NULL DEFAULT 0,
    success_member_count INT NOT NULL DEFAULT 0,
    joined_member_count INT NOT NULL DEFAULT 0,

    version INT NOT NULL DEFAULT 0,
    create_time DATETIME DEFAULT CURRENT_TIMESTAMP,
    update_time DATETIME DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,

    UNIQUE KEY uk_activity_id (activity_id),
    KEY idx_spu_id (spu_id)
);
```

说明：

```text
group_buy_team / group_buy_team_member 是事实源。
group_buy_activity_stats 是 CQRS 读模型。
统计表允许最终一致，可从事实表重建。
```

---

## 6. 活动动态统计事件更新规则

通过领域事件更新 `group_buy_activity_stats`。

### 6.1 TeamCreatedEvent

开团成功。

更新：

```text
active_team_count + 1
joined_member_count + 1
```

### 6.2 TeamJoinedEvent

参团成功。

更新：

```text
joined_member_count + 1
```

### 6.3 TeamSucceededEvent

成团。

更新：

```text
active_team_count - 1
success_team_count + 1
success_member_count + teamSize
```

### 6.4 TeamFailedEvent / TeamClosedEvent

团失败或超时关闭。

更新：

```text
active_team_count - 1
```

是否新增 `failed_team_count`，v2.0 暂不强制。

---

## 7. Redis ZSet 可参团 team 读模型

ZSet 只维护可加入的 team。

Key：

```text
groupbuy:activity:{activityId}:available-teams
```

当前已有 `TeamRankingRepository`，v2.0 继续使用。

### 7.1 ZSet 事件更新规则

#### TeamCreatedEvent

```text
ZADD activity available team
```

#### TeamJoinedEvent

如果未满：

```text
更新 score
```

如果已满：

```text
等待 TeamSucceededEvent 统一 ZREM
```

#### TeamSucceededEvent

```text
ZREM teamId
```

#### TeamFailedEvent / TeamClosedEvent

```text
ZREM teamId
```

### 7.2 score 规则

继续沿用当前既定排序规则。

当前实现是按剩余支付人数排序：

```text
score = remainingPayments
```

如果后续要优化，可以扩展为：

```text
优先快成团，再优先快过期
```

v2.0 不强制改 score 公式。

---

## 8. 领域事件设计

建议新增或补齐事件：

```text
TeamCreatedEvent
TeamJoinedEvent
TeamSucceededEvent
TeamFailedEvent
TeamClosedEvent
MemberPaidEvent
MemberCancelledEvent
MemberRefundedEvent
```

其中直接驱动 stats / zset 的关键事件：

```text
TeamCreatedEvent
TeamJoinedEvent
TeamSucceededEvent
TeamFailedEvent / TeamClosedEvent
```

`MemberPaidEvent` 是否单独存在看实现需要。

如果成团逻辑发生在 `memberPaid` 中，可以在支付后：

```text
未成团：发布 TeamJoinedEvent 或 MemberPaidEvent
成团：发布 TeamSucceededEvent
```

注意事件命名要表达业务事实，不要表达技术动作。

---

## 9. MQ Consumer 设计

### 9.1 来自订单服务/支付链路的 MQ 命令

新增消费者：

```text
GroupMemberPaidConsumer
CancelGroupMemberConsumer
RefundGroupMemberConsumer
CloseTimeoutTeamConsumer
```

消费命令：

```text
GroupMemberPaidCommandDTO
CancelGroupMemberCommandDTO
RefundGroupMemberCommandDTO
CloseTimeoutTeamCommandDTO
```

建议 topic：

```text
groupbuy.command.topic
```

用 tag 区分：

```text
MEMBER_PAID
CANCEL_MEMBER
REFUND_MEMBER
CLOSE_TIMEOUT_TEAM
```

如果当前 RocketMQ 使用方式暂不方便 tag 分发，也可以先分 topic。

### 9.2 groupbuy 内部投影消费者

用于更新 stats / zset：

```text
ActivityStatsProjectionConsumer
TeamRankingProjectionConsumer
```

消费拼团领域事件：

```text
groupbuy.event.topic
```

事件：

```text
TeamCreatedEvent
TeamJoinedEvent
TeamSucceededEvent
TeamFailedEvent
TeamClosedEvent
```

---

## 10. 状态转移接口改造

### 10.1 occupyTeamSeat

保留同步 RPC。

职责：

```text
1. 幂等检查 requestId。
2. OPEN_TEAM：创建 team + leader member。
3. JOIN_TEAM：CAS 占位 + 创建 member。
4. 返回 teamId / teamMemberId。
5. 发布 TeamCreatedEvent 或 TeamJoinedEvent。
```

注意：

```text
不要在 domain service 中直接更新 stats 表。
不要在 domain service 中直接操作 ZSet。
由领域事件投影消费者更新 stats / zset。
```

### 10.2 bindOrder

保留同步 RPC。

职责：

```text
1. 根据 teamMemberId 绑定 orderId。
2. 更新 member 状态。
3. leader 首单绑定后 team 状态 WAIT_LEADER_ORDER → FORMING。
```

保留同步原因：

```text
orderId 是订单生命周期主键。
后续取消/支付/退款事件都可能只携带 orderId 或 teamMemberId/orderId。
绑定太慢可能导致后续事件处理缺少关联。
```

### 10.3 memberPaid

从 RPC 改为 MQ consumer。

职责：

```text
1. member 状态改为 PAID/GROUPING。
2. team paidCount + 1。
3. 如果未成团，发布 TeamJoinedEvent 或 MemberPaidEvent。
4. 如果成团，team 状态改 SUCCESS，发布 TeamSucceededEvent。
```

### 10.4 cancelMember

从 RPC 改为 MQ consumer。

职责：

```text
1. member 状态改 CANCELLED。
2. 如果需要释放占位，更新 team locked/paid 计数。
3. 必要时发布 TeamFailedEvent / TeamClosedEvent 或 MemberCancelledEvent。
```

### 10.5 refundMember

从 RPC 改为 MQ consumer。

职责：

```text
1. member 状态改 REFUNDED。
2. 成团后退款不影响 successTeamCount / successMemberCount。
3. 成团前退款是否影响可参团人数，需要按状态机确定。
4. 发布 MemberRefundedEvent。
```

### 10.6 closeTimeoutTeam

从 RPC 改为 MQ consumer。

职责：

```text
1. team 非 SUCCESS 时关闭。
2. 状态改 FAILED_TIMEOUT。
3. 发布 TeamClosedEvent / TeamFailedEvent。
4. 后续由订单服务处理超时订单取消或退款。
```

---

## 11. 幂等要求

MQ consumer 必须幂等。

建议事件/命令都带：

```text
eventId / commandId
requestId
teamId
teamMemberId
orderId
occurredAt
```

消费者幂等方式：

```text
1. 基于业务状态机天然幂等。
2. 基于唯一键避免重复插入。
3. processed_event 表或 Redis 幂等 key。
```

重点防止：

```text
TeamSucceededEvent 重复消费导致 successTeamCount 重复 +1。
TeamClosedEvent 重复消费导致 activeTeamCount 重复 -1。
TeamCreatedEvent 重复消费导致 activeTeamCount 重复 +1。
```

---

## 12. Repository 改造

### 12.1 新增 ActivityStatsRepository

接口：

```java
public interface ActivityStatsRepository {

    ActivityStats queryByActivityId(Long activityId);

    void initIfAbsent(Long activityId, Long spuId);

    void increaseActiveTeam(Long activityId);

    void increaseJoinedMember(Long activityId);

    void markTeamSuccess(Long activityId, Integer teamSize);

    void decreaseActiveTeam(Long activityId);

    void rebuild(Long activityId);
}
```

### 12.2 新增 ActivityStats 模型

```text
domain/activity/model/ActivityStats.java
```

字段：

```text
activityId
spuId
successTeamCount
activeTeamCount
successMemberCount
joinedMemberCount
```

### 12.3 Infrastructure 新增

```text
ActivityStatsMapper
ActivityStatsPO
ActivityStatsRepositoryImpl
ActivityStatsMapper.xml
```

---

## 13. API DTO 调整

### 13.1 ShopDetailGroupResponseDTO

调整为：

```java
public class ShopDetailGroupResponseDTO implements Serializable {
    private Long activityId;
    private Long spuId;
    private Integer successTeamCount;
    private Integer activeTeamCount;
    private Integer successMemberCount;
    private Integer joinedMemberCount;
    private List<TeamDTO> topWaitingTeams;
}
```

### 13.2 TeamDTO

保留当前字段，必要时补充：

```java
private Integer remainingCount;
private Long expireTime;
```

如果已有则不改。

---

## 14. MyBatis / 配置补齐

检查并补齐：

```text
application-dev.yml
mybatis/config/mybatis-config.xml
mybatis/mapper/TeamMapper.xml
mybatis/mapper/TeamMemberMapper.xml
mybatis/mapper/ActivityStatsMapper.xml
```

确保：

```text
TeamMapper
TeamMemberMapper
ActivityStatsMapper
```

均有对应 XML 或注解 SQL。

---

## 15. 推荐落地顺序

### P0：RPC / MQ 边界调整

```text
1. IGroupBuyService 只保留 serveForShopDetail / occupyTeamSeat / bindOrder。
2. memberPaid / cancelMember / refundMember / closeTimeoutTeam 改为 MQ consumer。
3. 对应 trigger/rpc 删除相关方法。
```

### P0：活动动态统计读模型

```text
1. 新增 group_buy_activity_stats 表。
2. 新增 ActivityStats domain/repository/mapper。
3. serveForShopDetail 改为查 stats 表。
```

### P0：领域事件驱动 stats / zset

```text
1. occupyTeamSeat 发布 TeamCreatedEvent / TeamJoinedEvent。
2. memberPaid 成团时发布 TeamSucceededEvent。
3. closeTimeoutTeam 发布 TeamClosedEvent。
4. ActivityStatsProjectionConsumer 更新 stats。
5. TeamRankingProjectionConsumer 更新 ZSet。
```

### P1：幂等治理

```text
1. MQ command/event 增加唯一 id。
2. Consumer 基于状态机 + 幂等表/Redis key 防重复。
```

### P1：DTO / mapper / 配置收口

```text
1. ShopDetailGroupResponseDTO 字段调整。
2. MyBatis XML 补齐。
3. RocketMQ topic/tag 配置收口。
```

---

## 16. 最终结论

拼团服务 v2.0 的关键不是增加接口，而是重新划清通信方式：

```text
请求类通信：同步 RPC
通知类通信：RocketMQ 异步
```

最终边界：

```text
serveForShopDetail：同步 RPC，商品详情页读取
occupyTeamSeat：同步 RPC，订单创建前必须确认占位
bindOrder：同步 RPC，订单创建后必须尽快绑定 orderId
memberPaid：MQ 异步
cancelMember：MQ 异步
refundMember：MQ 异步
closeTimeoutTeam：MQ 异步
```

同时引入 CQRS 读模型：

```text
group_buy_activity_stats：活动动态统计
Redis ZSet：活动下 top 可参团 team
```

两者都由拼团领域事件驱动更新。

这套改完后，groupbuy-service 会更符合电商拼团业务的通信语义和读写模型。
