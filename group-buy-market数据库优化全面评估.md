# group-buy-market 数据库优化全面评估

## 一、这份评估解决什么问题

当前项目已经完成了数据库结构的第一阶段闭环：

```text
每个服务有一份完整 SQL
表结构基本齐全
MyBatis Mapper 已经承载主要读写语句
事务、TCC、Outbox、状态机已经进入实现
```

接下来不能简单地给每个查询字段都加索引。

数据库优化应该依次解决：

```text
1. DDL、Mapper、领域模型是否一致。
2. 唯一约束能否守住业务不变量。
3. 并发更新会不会丢数据或覆盖状态。
4. 高频查询能否命中正确的联合索引。
5. 定时扫描是否有范围、排序和批量上限。
6. 冗余索引是否增加了不必要的写放大。
7. 各服务是否真正使用独立数据库和独立连接池。
8. 上线后如何通过 EXPLAIN ANALYZE、慢日志和压测验证。
```

本次静态审查覆盖：

```text
12 份服务级 SQL 文件
35 张关系表
28 份 src/main 下的 Mapper XML
相关 Mapper 接口、仓储实现、事务入口和 application 配置
```

`target/classes` 中的编译产物不作为审查对象。

Auth 和 Search 当前不使用 MySQL：

```text
Auth → Redis
Search → Elasticsearch
```

所以真正使用关系型数据库的是 10 个服务。

---

## 二、先给总体结论

当前数据库设计不是需要推倒重来。

已经做得比较好的部分包括：

```text
业务主键和幂等键大多已经存在
资源状态机普遍使用条件 UPDATE
订单创建 Process 有租约和恢复扫描
Goods、Order、GroupBuy 已使用本地 Outbox
库存和活动配额使用数据库原子增减
SPU/SKU 规格唯一约束已经进入 DDL
主要对账任务都采用小批量扫描
```

但距离可上线还有三类问题。

### 2.1 第一类：确定性正确性缺陷

这些问题与数据量无关，即使只有一条数据也可能出错：

```text
多个服务仍共用同一个 group_buy_market 库
Inventory 批量查询写错表名
Refund 四个领域字段没有被 Mapper 持久化
Payment/Refund 缺少一单一实例的数据库唯一约束
Refund/Fulfillment 状态更新存在并发覆盖窗口
User 默认地址不是原子操作
Marketing 声明了抽奖次数限制但没有执行
Goods 当前活动 LIMIT 1 没有确定顺序，也没有禁止时间重叠
```

### 2.2 第二类：扫描和查询会随数据量恶化

```text
三个 Outbox 使用 OR NULL，并按另一列排序
Order 恢复扫描同时使用两个范围条件并按第三列排序
GroupBuy 两个超时扫描没有 LIMIT
Marketing 批量补价按 SPU 循环查券，形成 N+1
过期 AVAILABLE 券在数据库层不被过滤
```

### 2.3 第三类：配置尚未形成微服务数据库边界

```text
五个服务共用同一个库
所有服务使用 root
Order 仓库内没有 datasource 配置
每个服务使用 Hikari 默认最大 10 连接
JDBC 参数和超时不统一
Search 携带未使用的 MyBatis/MySQL 依赖
```

因此优化顺序应该是：

```text
先修正确性
→ 再统一独立库和连接池
→ 再改高频 SQL 与索引
→ 最后根据真实数据执行 EXPLAIN ANALYZE
```

---

## 三、整改优先级

### 3.1 P0：上线前必须处理

| 编号 | 服务 | 问题 | 后果 |
|---|---|---|---|
| P0-1 | 全局 | Goods、Inventory、GroupBuy、Marketing、User 共用 `group_buy_market` | 同名表尤其 `mq_outbox` 直接冲突，服务数据主权失效 |
| P0-2 | Order | 激活 dev profile，但仓库内没有 datasource 配置 | 没有外部配置时无法启动 |
| P0-3 | Inventory | `selectBySkuIds` 查询不存在的 `t_stock` | 商品详情批量库存查询直接失败 |
| P0-4 | Refund | 退货物流和退款完成时间没有进入 resultMap/INSERT/UPDATE | 字段被静默丢弃，重新查询永远为空 |
| P0-5 | Payment/Refund | 当前语义是一单一支付单、一单一退款单，但 `order_id` 只是普通索引 | 并发先查后插可创建重复业务实例 |
| P0-6 | Refund/Fulfillment | 先普通查询、领域校验、再按主键无条件 UPDATE | 两个并发状态转换可能后写覆盖先写 |
| P0-7 | Payment/Refund/Fulfillment | 本地事务内直接 `convertAndSend`，没有 Outbox | 数据提交与 MQ 发布存在双写窗口 |

### 3.2 P1：上线前建议处理

| 编号 | 服务 | 问题 |
|---|---|---|
| P1-1 | User | 清除默认地址和设置新默认地址不是一个事务，也没有串行化同一用户 |
| P1-2 | Goods | 当前活动查询 `LIMIT 1` 无 `ORDER BY`，活动重叠时结果不确定 |
| P1-3 | Goods | 硬删除 SPU/SKU/Activity，但没有内部级联或完整子表清理 |
| P1-4 | Goods/Order/GroupBuy | Outbox 到期扫描的过滤列与排序列不一致 |
| P1-5 | Order | Process 恢复扫描含两个范围条件并按第三列排序，现有联合索引只能有效利用其中一个范围 |
| P1-6 | GroupBuy | 队伍超时和待下单成员超时查询没有排序和 LIMIT |
| P1-7 | Marketing | 批量补价对每个 SPU 单独查询可用券，形成 N+1 |
| P1-8 | Marketing | 数据库不筛有效期，长期过期券仍以 AVAILABLE 状态被读取后交给 Java 丢弃 |
| P1-9 | Marketing | `daily_draw_limit/total_draw_limit` 只存不查；若它们是业务承诺，功能尚未闭环 |
| P1-10 | Inventory/GroupBuy | 资源原子更新和统计增量未刷新 `update_time` |
| P1-11 | 全局 | 没有连接池总预算、SQL 超时和慢查询观测 |

### 3.3 P2：有数据量后决定

```text
清理当前 Mapper 没有使用的辅助索引
是否将库存自然业务键直接作为主键
是否把大文本拆出主表
是否归档历史 Outbox 和事件日志
是否调整 UUID 存储格式
是否针对运营列表增加 status + time 索引
```

这些不能只凭静态代码立即决定，需要真实行数、慢日志和执行计划。

---

## 四、全局数据库部署与连接配置

## 4.1 一个 MySQL 实例，每个服务一个库

本地资源有限时，推荐：

```text
一个 MySQL 实例
├── group_buy_market_user
├── group_buy_market_goods
├── group_buy_market_inventory
├── group_buy_market_groupbuy
├── group_buy_market_order
├── group_buy_market_payment
├── group_buy_market_refund
├── group_buy_market_fulfillment
├── group_buy_market_marketing
└── group_buy_market_media
```

Auth 与 Search 不创建 MySQL 库。

当前以下配置仍然指向同一个 `group_buy_market`：

```text
Goods
Inventory
GroupBuy
Marketing
User
```

证据：

- [Goods application.yml](group-buy-market-goods/group-buy-market-goods-trigger/src/main/resources/application.yml)
- [Inventory application.yml](group-buy-market-inventory/group-buy-market-inventory-trigger/src/main/resources/application.yml)
- [GroupBuy application.yml](group-buy-market-groupbuy/group-buy-market-groupbuy-trigger/src/main/resources/application.yml)
- [Marketing application.yml](group-buy-market-marketing/group-buy-market-marketing-trigger/src/main/resources/application.yml)
- [User application.yml](group-buy-market-user/group-buy-market-user-trigger/src/main/resources/application.yml)

Goods 和 GroupBuy 都有名为 `mq_outbox` 的表，而且字段并不完全相同。

如果放在同一个库中，`CREATE TABLE IF NOT EXISTS` 只会保留先创建的那一张，另一个服务随后运行时可能直接出现缺列或语义串库。

### 4.2 每个服务独立账号

不应该继续让所有服务使用 `root/root`。

推荐：

```text
gbm_user       → 只能访问 group_buy_market_user.*
gbm_goods      → 只能访问 group_buy_market_goods.*
gbm_inventory  → 只能访问 group_buy_market_inventory.*
...
```

运行账号只授予：

```text
SELECT
INSERT
UPDATE
DELETE
```

DDL 权限交给部署账号，不交给应用运行账号。

这样即使所有库位于同一个 MySQL 实例，业务代码也无法跨库直写。

### 4.3 JDBC 配置统一使用环境变量

每个服务采用相同模板，只替换库名和变量前缀：

```yaml
spring:
  datasource:
    url: ${GOODS_DB_URL:jdbc:mysql://127.0.0.1:3306/group_buy_market_goods?useUnicode=true&characterEncoding=UTF-8&serverTimezone=Asia/Shanghai&useSSL=false&connectTimeout=3000&socketTimeout=10000}
    username: ${GOODS_DB_USERNAME:gbm_goods}
    password: ${GOODS_DB_PASSWORD:}
    driver-class-name: com.mysql.cj.jdbc.Driver
```

不要为了方便加入：

```text
allowMultiQueries=true
```

当前 Mapper 不需要多语句执行，开启它会扩大 SQL 注入后的破坏面。

`rewriteBatchedStatements=true` 只有在真正使用 JDBC/MyBatis Batch Executor 时才有效，当前逐条循环 INSERT 不会因为加参数自动变成批量写。

### 4.4 本机连接池总预算

本机同时启动 10 个数据库服务时，不适合每个服务都使用 Hikari 默认 10 条连接。

建议起点：

| 服务类型 | 服务 | maximum-pool-size |
|---|---|---:|
| 核心交易 | Order、Inventory、Goods、GroupBuy、Marketing | 5 |
| 辅助业务 | User、Payment、Refund、Fulfillment、Media | 3 |
| 合计 | 10 个服务 | 40 |

统一模板：

```yaml
spring:
  datasource:
    hikari:
      minimum-idle: 1
      maximum-pool-size: 5
      connection-timeout: 3000
      validation-timeout: 1000
      idle-timeout: 300000
      max-lifetime: 1500000
```

辅助服务把最大连接数改为 3。

`max-lifetime` 必须小于 MySQL 或网络设备的连接回收时间。

本地 MySQL 的 `max_connections` 可以先设为 80：

```text
应用最大连接约 40
+ 启动抖动和临时扩容
+ 管理与排障连接
```

上线后不能继续使用这个固定值，应该按：

```text
所有实例 maximumPoolSize 总和
+ 发布期间双倍实例
+ 管理预留
```

重新计算。

### 4.5 MySQL 实例建议

当前项目适合 MySQL 8.0，统一：

```text
Engine：InnoDB
字符集：utf8mb4
排序规则：所有业务库一致
SQL Mode：STRICT_TRANS_TABLES
时区：与应用约定一致
```

本机同时运行 MySQL、Redis、RocketMQ、ZooKeeper、Elasticsearch 和 12 个服务时，Buffer Pool 不宜机械设置为物理内存的 70%。

建议起点：

```text
16 GB 内存机器：innodb_buffer_pool_size 约 1 GB
32 GB 内存机器：约 2 GB
```

等数据库成为独占节点后，再提高到节点内存的 50% 至 70%。

必须开启慢查询日志，初始阈值建议 200ms 至 500ms，而不是等线上出现超时才排查。

---

## 五、User 服务

DDL：[V100__user_schema.sql](group-buy-market-user/docs/sql/v1.0/V100__user_schema.sql)

Mapper：

- [UserMapper.xml](group-buy-market-user/group-buy-market-user-infrastructure/src/main/resources/mybatis/mapper/UserMapper.xml)
- [AddressMapper.xml](group-buy-market-user/group-buy-market-user-infrastructure/src/main/resources/mybatis/mapper/AddressMapper.xml)

### 5.1 当前索引评价

`t_user`：

```text
PRIMARY KEY(id)       → selectById、selectByIds
UNIQUE(phone)         → selectByPhone、手机号唯一性
```

完全匹配，不需要增加普通索引。

`t_address`：

```text
(user_id, is_default, create_time)
```

能够同时支持：

```sql
WHERE user_id = ?
ORDER BY is_default DESC, create_time DESC
```

也能支持按 `user_id` 清空默认地址。

这个索引应保留，不需要再添加单列 `user_id` 索引。

### 5.2 默认地址并发问题

当前流程：

```text
clearDefault(userId)
→ setDefault(addressId, userId)
```

没有事务，也没有锁定该用户。

两个并发请求可能各自把不同地址设置为默认。

最小修复方案：

```text
Application 方法开启事务
→ SELECT t_user WHERE id=? FOR UPDATE
→ 清除默认项
→ 设置目标默认项
→ 提交
```

新增第一个地址时也使用同一用户行锁，避免两个并发首地址都成为默认地址。

这里不需要新索引；需要的是事务和串行化点。

### 5.3 ID 配置不一致

DDL 注释说明 User/Address ID 由应用生成，INSERT 也显式写入 `id`，但 Mapper 同时配置了 `useGeneratedKeys=true`。

应该二选一：

```text
保留应用 ID → 移除 useGeneratedKeys
改数据库自增 → DDL 增加 AUTO_INCREMENT，INSERT 不再传 id
```

不要同时表达两种 ID 主权。

### 5.4 时间字段

User 使用 `DATETIME + NOW()`，PO 使用 `Date`，内部是一致的。

其他服务大多使用 Unix 秒。

没有必要仅为了形式统一立即迁移 User，但跨服务消息必须明确单位，禁止同名 `createTime` 有的传秒、有的传毫秒。

### 5.5 初始数据

User 当前没有必须通过 SQL 初始化的业务数据。

管理员账号不建议在生产 SQL 中保存固定手机号或默认凭据，应通过一次性安全引导流程创建。

---

## 六、Goods 服务

DDL：[V100__goods_schema.sql](group-buy-market-goods/docs/sql/v1.0/V100__goods_schema.sql)

主要 Mapper：

- [SpuMapper.xml](group-buy-market-goods/group-buy-market-goods-infrastructure/src/main/resources/mybatis/mapper/SpuMapper.xml)
- [SkuMapper.xml](group-buy-market-goods/group-buy-market-goods-infrastructure/src/main/resources/mybatis/mapper/SkuMapper.xml)
- [SpecKeyMapper.xml](group-buy-market-goods/group-buy-market-goods-infrastructure/src/main/resources/mybatis/mapper/SpecKeyMapper.xml)
- [SpecValueMapper.xml](group-buy-market-goods/group-buy-market-goods-infrastructure/src/main/resources/mybatis/mapper/SpecValueMapper.xml)
- [ActivityMapper.xml](group-buy-market-goods/group-buy-market-goods-infrastructure/src/main/resources/mybatis/mapper/ActivityMapper.xml)
- [ProductSalesMapper.xml](group-buy-market-goods/group-buy-market-goods-infrastructure/src/main/resources/mybatis/mapper/ProductSalesMapper.xml)

### 6.1 已经合理的部分

```text
SPU 按主键读取
SpecKey 使用 (spu_id, sort_order, id) 完成有序读取
SpecValue 分别为按 SPU 和按 SpecKey 的有序读取建立联合索引
SKU 使用 (spu_id, spec_signature) 保证组合唯一
销量统计以 spu_id 为主键，原子累加并递增版本
销量事件使用 (order_id, message_type) 保证业务幂等
```

### 6.2 重复索引

`sku` 同时存在：

```text
KEY idx_sku_spu_id (spu_id)
UNIQUE KEY uk_sku_spu_spec (spu_id, spec_signature)
```

后一个索引的最左列已经是 `spu_id`，可以支持 `WHERE spu_id=?`。

因此 `idx_sku_spu_id` 是重复索引候选，建议从最终 CREATE TABLE 中删除。

`product_sales_event_log` 同时存在：

```text
UNIQUE(order_id, message_type)
KEY(order_id)
```

单列 `order_id` 同样被唯一联合索引覆盖，也是删除候选。

`idx_sales_event_spu` 当前没有 Mapper 使用，但未来按 SPU 对账时有价值，可以暂时保留。

### 6.3 当前活动查询不确定

当前 SQL：

```sql
WHERE spu_id = ?
  AND status = 1
  AND start_time <= NOW
  AND end_time >= NOW
LIMIT 1
```

如果同一 SPU 出现两个时间重叠且启用的活动，数据库可以任意返回一个。

最重要的不是再加一条索引，而是：

```text
创建和修改活动时禁止同一 SPU 的启用时间窗口重叠
```

查询仍应增加确定性排序：

```sql
ORDER BY start_time DESC, id DESC
LIMIT 1
```

现有 `(spu_id,status,start_time,end_time)` 可以先保留。

两个时间范围条件不可能被一个普通 B-Tree 同时完美利用，需要用真实数据执行 EXPLAIN ANALYZE；不建议为了 `end_time` 再建第二条近似索引。

### 6.4 ActivityItem 业务唯一性

同一活动下，同一 SKU 正常只应该出现一次。

当前只有两个普通索引：

```text
(activity_id)
(sku_id)
```

建议最终结构改成：

```text
UNIQUE(activity_id, sku_id)
KEY(sku_id)
```

唯一联合索引同时支持按活动查询，可以删除原单列 `activity_id` 索引。

### 6.5 硬删除风险

当前删除 SPU 只删除 `spu`；删除 Activity 只删除 `activity`。

系统没有内部外键，也没有完整删除：

```text
SKU
SpecKey
SpecValue
ActivityItem
销量投影
跨服务库存引用
```

因此已进入交易链路的 SPU/SKU 不应硬删除：

```text
SPU → 下架
SKU → 禁用
Activity → 禁用
```

草稿且从未被引用的数据如果允许物理删除，应在一个本地事务中显式清理所有子表。

微服务不使用跨服务外键是正确的，但这不意味着服务内部可以留下孤儿记录。

### 6.6 JSON 字段

以下字段使用 JSON 是合理的：

```text
carousel_images
detail_images
tags
spec_json
```

因为它们随 SPU/SKU 整体读写，不参与 MySQL 条件搜索。

需要在应用层限制：

```text
图片数量
标签数量和长度
JSON 总大小
规格维度数量
```

不要给这些 JSON 字段建立 MySQL JSON 路径索引；检索职责属于 Elasticsearch。

### 6.7 初始数据

Goods 不需要生产种子数据。

SPU、SKU、规格、活动和库存都应通过运营或业务接口创建，不应写死在建库脚本中。

---

## 七、Inventory 服务

DDL：[V100__inventory_schema.sql](group-buy-market-inventory/docs/sql/v1.0/V100__inventory_schema.sql)

Mapper：

- [StockMapper.xml](group-buy-market-inventory/group-buy-market-inventory-infrastructure/src/main/resources/mybatis/mapper/StockMapper.xml)
- [ActivityQuotaMapper.xml](group-buy-market-inventory/group-buy-market-inventory-infrastructure/src/main/resources/mybatis/mapper/ActivityQuotaMapper.xml)
- [OrderInventoryMapper.xml](group-buy-market-inventory/group-buy-market-inventory-infrastructure/src/main/resources/mybatis/mapper/OrderInventoryMapper.xml)
- [OrderInventoryItemMapper.xml](group-buy-market-inventory/group-buy-market-inventory-infrastructure/src/main/resources/mybatis/mapper/OrderInventoryItemMapper.xml)

### 7.1 P0：批量查询表名错误

当前批量查询使用：

```sql
SELECT * FROM t_stock WHERE sku_id IN (...)
```

DDL 中只有：

```text
t_sku_stock
```

应直接修正为 `t_sku_stock`。

这是确定性运行错误，不需要 EXPLAIN。

### 7.2 库存原子增减本身是安全的

例如：

```sql
UPDATE t_sku_stock
SET available_stock = available_stock - ?,
    locked_stock = locked_stock + ?
WHERE sku_id = ?
  AND available_stock >= ?
```

InnoDB 会对目标记录加排他锁，并在获得锁后重新判断条件。

调用方也检查了影响行数是否为 1。

因此不需要仅因为 SQL 没有 `version` 就再加一次乐观锁。

当前更重要的是：

```text
保持所有多 SKU 资源按稳定 skuId 顺序加锁
检查每次 UPDATE 影响行数
整个多 SKU 操作处于同一事务
```

当前领域服务已经按稳定顺序处理资源，应保留。

### 7.3 更新时间没有刷新

Stock 和 ActivityQuota 的四类增量 SQL 都没有修改 `update_time`：

```text
lock
confirm
release
refund
```

DDL 却将其定义为最后更新时间。

每次原子更新都应同时：

```sql
update_time = UNIX_TIMESTAMP()
```

否则排障和对账看到的是资源创建时间附近的旧值。

### 7.4 索引评价

```text
t_sku_stock UNIQUE(sku_id)                         → 单个和批量库存读取
t_activity_quota UNIQUE(activity_id, sku_id)       → 单个和批量活动配额读取
t_order_inventory UNIQUE(order_id)                 → TCC 分支读取和 FOR UPDATE
t_order_inventory (status, create_time)            → RESERVED 对账扫描
t_order_inventory_item UNIQUE(order_inventory_id, sku_id)
```

这些索引都与当前关键路径匹配。

候选冗余索引：

```text
idx_order_inventory_request(request_id)
idx_quota_sku(sku_id)
```

当前 Mapper 没有对应查询。上线后确认没有运维 SQL 再决定删除。

### 7.5 自然键作为主键

`t_sku_stock` 的所有访问都使用 `sku_id`，内部 `id` 当前没有查询价值。

长期可以考虑：

```text
直接使用 sku_id 作为主键
删除额外 id 和 UNIQUE(sku_id)
```

`t_activity_quota` 也可以考虑 `(activity_id,sku_id)` 复合主键。

但这是结构简化，不是当前性能阻塞；现阶段保留也完全可用。

### 7.6 初始数据

库存不应预置虚假数据。

上线时由商品上架或库存管理流程创建 SKU 库存记录，并校验恒等式：

```text
total_stock = available_stock + locked_stock + sold_stock
```

---

## 八、GroupBuy 服务

DDL：[V100__groupbuy_schema.sql](group-buy-market-groupbuy/docs/sql/v1.0/V100__groupbuy_schema.sql)

Mapper：

- [TeamMapper.xml](group-buy-market-groupbuy/group-buy-market-groupbuy-infrastructure/src/main/resources/mybatis/mapper/TeamMapper.xml)
- [TeamMemberMapper.xml](group-buy-market-groupbuy/group-buy-market-groupbuy-infrastructure/src/main/resources/mybatis/mapper/TeamMemberMapper.xml)
- [ActivityStatsMapper.xml](group-buy-market-groupbuy/group-buy-market-groupbuy-infrastructure/src/main/resources/mybatis/mapper/ActivityStatsMapper.xml)
- [MqOutboxMapper.xml](group-buy-market-groupbuy/group-buy-market-groupbuy-infrastructure/src/main/resources/mybatis/mapper/MqOutboxMapper.xml)

### 8.1 成员支付计数不需要额外 version CAS

当前链路是：

```text
锁定 TeamMember
→ WAIT_PAY CAS 为 GROUPING
→ 原子增加 Team.paid_count
→ 达到目标后将 Team 改为 SUCCESS
```

重复支付无法再次通过成员状态 CAS。

同一 Team 行的多个原子 UPDATE 也会由 InnoDB 串行执行。

所以不能仅因为 Team 计数 SQL 没有 `version` 就认定并发错误。

应该保留现有成员幂等状态机和影响行数检查。

### 8.2 两个超时扫描必须有界

当前：

```text
selectTimeoutTeams
selectTimeoutPendingOrders
```

都没有 `ORDER BY` 和 `LIMIT`。

数据增长后，一次任务可能读取所有历史超时记录。

建议统一为：

```sql
WHERE status = ? AND expire_time <= ?
ORDER BY expire_time, id
LIMIT ?
```

成员扫描对应：

```sql
WHERE status = ? AND create_time <= ?
ORDER BY create_time, id
LIMIT ?
```

对应索引：

```text
t_group_team(status, expire_time, id)
t_group_team_member(status, create_time, id)
```

如果查询继续一次传两个 Team 状态，可先保留 `IN`，通过 EXPLAIN ANALYZE 判断是否需要拆成两个批次；不要预先改成 UNION。

### 8.3 活动统计兜底查询

原始团表兜底统计：

```sql
WHERE activity_id = ? AND status = 'SUCCESS'
```

现有索引只有 `(activity_id)`。

建议改为：

```text
(activity_id, status)
```

它仍然支持仅按 activity_id 查询，并减少 SUCCESS 聚合需要扫描的行数。

正常商品详情已经读取 `group_buy_activity_stats`，原始聚合应只作为重建和降级来源。

### 8.4 ActivityStats 更新时间失真

所有统计增量都会递增 `version`，但没有更新 `update_time`。

应在每条统计 UPDATE 中同步更新时间。

`INSERT` 依赖 `DEFAULT (UNIX_TIMESTAMP())`，需要确认生产 MySQL 版本支持表达式默认值；更稳妥的是由 Mapper 显式写入创建和更新时间。

### 8.5 索引候选

当前 Mapper 没有按以下字段查询：

```text
t_group_team.sku_id
t_group_team.leader_user_id
t_group_team_member.user_id
group_buy_activity_stats.spu_id
```

对应索引属于候选清理项，但可能服务于未来用户中心、运营排查和统计接口。

先通过慢日志和产品查询需求确认，不立即删除。

### 8.6 初始数据

GroupBuy 不需要预置队伍、成员、分支或统计记录。

ActivityStats 应在第一次真实活动行为时创建，或由重建任务从 Team/Member 事实生成。

---

## 九、Order 服务

DDL：[V100__order_schema.sql](group-buy-market-order/docs/sql/v1.0/V100__order_schema.sql)

Mapper：

- [OrderMapper.xml](group-buy-market-order/group-buy-market-order-infrastructure/src/main/resources/mybatis/mapper/OrderMapper.xml)
- [OrderItemMapper.xml](group-buy-market-order/group-buy-market-order-infrastructure/src/main/resources/mybatis/mapper/OrderItemMapper.xml)
- [OrderCreationProcessMapper.xml](group-buy-market-order/group-buy-market-order-infrastructure/src/main/resources/mybatis/mapper/OrderCreationProcessMapper.xml)
- [OrderIdAllocMapper.xml](group-buy-market-order/group-buy-market-order-infrastructure/src/main/resources/mybatis/mapper/OrderIdAllocMapper.xml)
- [MqOutboxMapper.xml](group-buy-market-order/group-buy-market-order-infrastructure/src/main/resources/mybatis/mapper/MqOutboxMapper.xml)

### 9.1 主业务索引

```text
t_order PRIMARY(id)                    → 按订单查询
t_order UNIQUE(request_id)             → 下单幂等
t_order_item UNIQUE(order_id, sku_id)  → 加载订单明细并防重复 SKU
t_order_create_process UNIQUE(request_id)
t_order_create_process UNIQUE(order_id)
```

关键点查询已经有正确索引。

`t_order` 的 user/activity/team/status 索引当前 Mapper 没有使用，但它们明显面向未来订单列表、活动订单和运营查询，不建议在接口尚未完成时贸然删除。

### 9.2 ID 分配器当前是安全的

分配器使用：

```text
INSERT ... ON DUPLICATE KEY UPDATE LAST_INSERT_ID(order_id)
→ SELECT LAST_INSERT_ID()
```

`LAST_INSERT_ID()` 是连接级状态。

当前调用位于 `REQUIRES_NEW` Spring 事务中，两条 Mapper 语句复用同一连接，所以当前实现安全。

真正的约束是：

```text
不能把两条 SQL 移出事务
不能异步跨线程执行
不能在中间切换数据源
```

### 9.3 恢复扫描索引无法完美匹配

当前查询：

```sql
WHERE status = 'TRYING'
  AND lease_until < ?
  AND decision_deadline <= ?
ORDER BY last_progress_at
LIMIT ?
```

索引：

```text
(status, lease_until, decision_deadline, last_progress_at)
```

B-Tree 在 `lease_until` 进入范围后，后面的 `decision_deadline` 无法继续成为高效搜索边界，排序也通常需要额外 filesort。

这里没有通过换一下联合索引顺序就能同时解决两个范围和一个排序。

推荐先收敛业务不变量：

```text
任何 lease_until 都不得晚于 decision_deadline
```

如果该不变量成立，最终决策超时扫描可以简化为：

```sql
WHERE status = 'TRYING'
  AND decision_deadline <= ?
ORDER BY decision_deadline, id
LIMIT ?
```

索引改为：

```text
(status, decision_deadline, id)
```

如果必须保留两个条件，则保留现有索引，并通过 EXPLAIN ANALYZE 观察 TRYING 活跃行数，不要再添加一个列顺序相近的重复索引。

### 9.4 Outbox

Order Outbox 与 Goods/GroupBuy 存在同样的扫描问题，见第十四章统一方案。

`idx_order_outbox_deliver(deliver_at)` 当前没有 Mapper 查询使用。

`deliver_at` 是发送时转换 RocketMQ 延时级别的消息属性，而不是数据库扫描条件。因此该索引可以作为删除候选。

### 9.5 初始数据

`t_order_id_alloc` 不需要手工插入起始记录，AUTO_INCREMENT 会自行分配。

订单、流程、明细和 Outbox 都必须由业务产生，生产初始化脚本应为空。

---

## 十、Payment 服务

DDL：[V100__payment_schema.sql](group-buy-market-payment/docs/sql/v1.0/V100__payment_schema.sql)

Mapper：[PaymentOrderMapper.xml](group-buy-market-payment/group-buy-market-payment-infrastructure/src/main/resources/mybatis/mapper/PaymentOrderMapper.xml)

### 10.1 一单一支付单必须下沉为唯一约束

当前领域服务：

```text
先按 order_id 查询
存在则返回
不存在则创建
```

两个并发事务仍可能同时查不到并各自插入。

当前 Mapper 又使用：

```sql
WHERE order_id = ? LIMIT 1
```

这说明当前模型不是多次支付尝试表，而是一单一支付聚合。

因此最终 DDL 应使用：

```text
UNIQUE(order_id)
```

并删除普通 `idx_payment_order_id`。

唯一冲突应重读已存在支付单，按幂等成功处理。

### 10.2 不要添加当前用不到的状态索引

当前没有：

```text
按 status 扫描支付单
按 status + create_time 分页
```

因此现在不需要添加支付状态索引。

等真正加入支付超时关闭或对账扫描，再根据真实 SQL 建 `(status,时间,id)` 联合索引。

`channel_order_no` 当前也没有查询方法；如果未来以第三方流水回查，建议升级为非空时唯一，而不是仅普通索引。

### 10.3 大字段

`pay_form` 和 `channel_response` 是 LONGTEXT，点查支付单会使用 `SELECT *` 将它们一并读取。

当前流量下可以接受。

若未来支付列表成为高频接口，应显式列出摘要字段，不要为了列表读取渠道原始响应；暂时无需拆表。

### 10.4 可靠消息

支付成功和退款成功事件直接通过 RocketMQ 发布，没有本地 Outbox。

生产上线前应增加：

```text
支付状态 + mq_outbox 同事务
后台扫描补发
消费者业务幂等
```

否则数据库提交成功后发送失败会丢事件。

---

## 十一、Refund 服务

DDL：[V100__refund_schema.sql](group-buy-market-refund/docs/sql/v1.0/V100__refund_schema.sql)

Mapper：[RefundOrderMapper.xml](group-buy-market-refund/group-buy-market-refund-infrastructure/src/main/resources/mybatis/mapper/RefundOrderMapper.xml)

### 11.1 P0：四个字段没有持久化

DDL、PO 和领域模型拥有：

```text
return_logistics_company
return_logistics_no
return_ship_time
refund_time
```

但 Mapper：

```text
resultMap 不读取
INSERT 不写入
UPDATE 不更新
```

`shipGoods()` 和退款成功逻辑即使给对象赋值，落库后也会丢失。

必须同时修正 resultMap、INSERT 和 UPDATE。

### 11.2 一单一退款单唯一约束

当前项目只支持整单全量退款，领域服务按 order_id 查已有退款单后幂等返回。

因此：

```text
UNIQUE(order_id)
```

比普通索引更符合当前业务不变量。

未来支持部分退款或多次售后时，再引入退款明细或售后单，不应该现在依赖 `LIMIT 1` 隐藏重复数据。

### 11.3 状态并发覆盖

当前所有状态变化都是：

```text
普通 SELECT
→ 内存中校验状态
→ UPDATE ... WHERE id=?
```

审批和驳回同时发生时，两个事务可能都读取 APPLIED，并分别通过校验，最后提交者覆盖前者。

建议删除通用整行状态 UPDATE，按业务动作建立条件更新：

```sql
UPDATE t_refund_order
SET status = ?, ...
WHERE id = ? AND status = ?
```

影响行数不是 1 时重新读取并按幂等或冲突分类。

这比单纯增加索引更重要。

### 11.4 当前未使用索引

`idx_refund_user_status(user_id,status)` 当前没有 Mapper 使用。

如果近期要实现用户退款列表则保留；否则它是写放大候选。

### 11.5 可靠消息

Refund 直接发送 RefundApplied、RefundApproved、RefundSucceeded 和 RefundPaymentCommand，没有本地 Outbox，应与 Payment 一并补齐。

---

## 十二、Fulfillment 服务

DDL：[V100__fulfillment_schema.sql](group-buy-market-fulfillment/docs/sql/v1.0/V100__fulfillment_schema.sql)

Mapper：[FulfillmentOrderMapper.xml](group-buy-market-fulfillment/group-buy-market-fulfillment-infrastructure/src/main/resources/mybatis/mapper/FulfillmentOrderMapper.xml)

### 12.1 唯一约束正确

```text
UNIQUE(order_id)
```

已经保证一笔订单只创建一张履约单，并支持按 order_id 点查。

### 12.2 状态更新需要 CAS

发货、到货、收货、退款都是：

```text
普通 SELECT
→ 领域校验
→ UPDATE WHERE id
```

与 Refund 相同，存在并发状态覆盖窗口。

建议为每个动作使用期望状态条件：

```text
WAIT_SHIP → SHIPPED
SHIPPED → ARRIVED
ARRIVED → RECEIVED
允许的状态集合 → REFUNDED
```

每条 SQL 检查影响行数。

### 12.3 当前辅助索引尚未使用

```text
idx_fulfillment_user(user_id)
idx_fulfillment_status(status)
```

当前 Mapper 只有按 order_id 查询。

不要现在把它们扩成更多联合索引。等用户履约列表、待发货后台或超时任务出现后，再按照具体的 `WHERE + ORDER BY` 修改。

### 12.4 可靠消息

FulfillmentShipped/FulfillmentArrived 直接发送 MQ，没有 Outbox，需要补齐本地事务可靠发布。

---

## 十三、Marketing 服务

DDL：[V100__marketing_schema.sql](group-buy-market-marketing/docs/sql/v1.0/V100__marketing_schema.sql)

Mapper：[MarketingMapper.xml](group-buy-market-marketing/group-buy-market-marketing-infrastructure/src/main/resources/mybatis/mapper/MarketingMapper.xml)

### 13.1 已经合理的索引

```text
user_coupon(user_id, spu_id, status)       → 单 SPU 可用券查询
user_coupon(user_id, template_id)          → 用户领取次数
coupon_template(spu_id, status)            → 有效券模板
order_coupon UNIQUE(order_id)               → TCC 分支幂等
order_coupon(status, create_time)           → RESERVED 对账
lottery_prize(activity_id)                  → 奖池加载
draw_record UNIQUE(request_id)              → 抽奖请求幂等
draw_record(activity_id,user_id,create_time) → 用户活动抽奖计数基础
```

### 13.2 批量补价存在 N+1

`batchQueryBestCouponPrice` 循环每个 SPU 调用一次：

```sql
WHERE user_id=? AND spu_id=? AND status='AVAILABLE'
```

一页 20 个 SPU 就会产生 20 次数据库查询。

应该改成一次：

```sql
WHERE user_id = ?
  AND status = 'AVAILABLE'
  AND spu_id IN (...)
  AND valid_from <= ?
  AND valid_until >= ?
```

在 Java 中按 spuId 分组并选最大优惠。

可评估索引：

```text
(user_id, status, spu_id, valid_until)
```

这条索引与现有 `(user_id,spu_id,status)` 不应长期同时保留。

选择哪一个取决于最终是否以批量查询为主，需要用两种真实 SQL 做 EXPLAIN ANALYZE 后二选一。

### 13.3 过期券应在数据库层过滤

当前 SQL 只筛 `AVAILABLE`，然后 Java 调用 `isEffective()` 丢弃过期券。

随着历史券增加，一次商品详情可能读取大量无效记录。

至少应把：

```text
valid_from <= now
valid_until >= now
```

加入 SQL。

还应有过期任务把 AVAILABLE 更新为 EXPIRED，避免状态语义长期失真。

### 13.4 抽奖次数限制尚未生效

LotteryActivity 存在：

```text
daily_draw_limit
total_draw_limit
```

但抽奖流程没有任何计数查询或原子限制。

如果这两个字段属于真实产品规则，则必须补齐。

现有 `(activity_id,user_id,create_time)` 可以支持：

```text
总次数：activity_id + user_id
当日次数：activity_id + user_id + create_time 范围
```

但简单的“先 COUNT 再 INSERT”仍然会在并发下超限。

低复杂度可靠做法是建立用户活动计数行，并用一条条件 UPDATE 原子增加；或者锁定该用户活动计数行后检查并写 DrawRecord。

### 13.5 初始数据

优惠券、抽奖活动和奖品都是运营业务数据，不属于数据库基础种子。

生产初始化脚本不应凭空创建优惠券或抽奖活动。

---

## 十四、三个 Outbox 的统一优化

当前 Goods、Order、GroupBuy 都使用：

```sql
WHERE status='PENDING'
  AND (next_retry_time IS NULL OR next_retry_time <= ?)
ORDER BY create_time
LIMIT ?
```

索引为：

```text
(status, next_retry_time, create_time)
```

问题有两个：

```text
OR NULL 增加范围规划复杂度
next_retry_time 进入范围后，索引通常不能再直接满足 create_time 排序
```

不能断言一定全表扫描，但随着 PENDING 增长，容易出现范围扫描后 filesort。

建议统一语义：

```text
next_retry_time 永不为空
首次写入时 next_retry_time = create_time
失败后改为下一次重试时间
```

扫描改成：

```sql
WHERE status = 'PENDING'
  AND next_retry_time <= ?
ORDER BY next_retry_time, create_time, message_id
LIMIT ?
```

最终索引：

```text
(status, next_retry_time, create_time, message_id)
```

还需要：

```text
限制 last_error 长度，避免异常堆栈无限写入
定期归档或删除 SENT 历史记录
监控最老 PENDING 年龄，而不只监控条数
多实例扫描允许重复发送，消费者继续保持业务幂等
```

如果未来引入 `SENDING + lease` 抢占，可再评估 `FOR UPDATE SKIP LOCKED`，当前规模不必提前增加这层复杂度。

---

## 十五、Media 服务

DDL：[V100__media_asset.sql](group-buy-market-media/docs/sql/v1.0/V100__media_asset.sql)

Mapper：[MediaAssetMapper.xml](group-buy-market-media/group-buy-market-media-infrastructure/src/main/resources/mybatis/mapper/MediaAssetMapper.xml)

### 15.1 当前主路径正确

```text
PRIMARY(asset_id)             → 资产点查
UNIQUE(object_key)            → OSS 对象唯一
UPDATE WHERE asset_id+version → 乐观锁
```

仓储会检查 UPDATE 影响行数，不存在静默并发覆盖。

### 15.2 两个辅助索引需要与功能配套

```text
(owner_id, usage, status)
(status, created_at)
```

当前 Mapper 没有对应查询。

后者适合未来清理长期 PENDING 资产，应补：

```sql
WHERE status='PENDING' AND created_at<=?
ORDER BY created_at,asset_id
LIMIT ?
```

前者只有在提供“查询我的资产”接口时才有价值。

在对应功能出现以前可以保留，数据量稳定后再根据索引使用统计决定是否删除。

### 15.3 UUID 主键

`VARCHAR(36)` UUID 会比顺序 BIGINT 占用更多聚集索引空间。

但 Media 写入频率不高，改为 `BINARY(16)` 会增加接口和排障复杂度，当前没有必要优化。

### 15.4 初始数据

Media 没有关系型种子数据；Bucket、用途规则和权限属于配置，不应插入资产表。

---

## 十六、Auth 与 Search

### 16.1 Auth

Auth 当前没有关系表，SQL 文件明确保持为空，这是正确的。

Session 和 RefreshToken 使用 Redis TTL，不应该为了“每个服务都要有数据库”而创建虚构表。

### 16.2 Search

Search 当前只使用 Elasticsearch，SQL 文件保持为空也是正确的。

但 Search 的 POM 仍包含 MyBatis 和 MySQL Connector 依赖：

- [Search Infrastructure POM](group-buy-market-search/group-buy-market-search-infrastructure/pom.xml)
- [Search Trigger POM](group-buy-market-search/group-buy-market-search-trigger/pom.xml)

应删除未使用依赖，避免自动配置噪声和错误架构信号。

这不会改变 Search 查询逻辑。

---

## 十七、索引最终调整清单

### 17.1 明确应该新增或替换

| 服务 | 表 | 最终建议 |
|---|---|---|
| Goods | activity_item | `UNIQUE(activity_id,sku_id)` 替代普通 `(activity_id)` |
| GroupBuy | t_group_team | `(status,expire_time,id)` 支持有界超时扫描 |
| GroupBuy | t_group_team_member | `(status,create_time,id)` 支持有界超时扫描 |
| GroupBuy | t_group_team | `(activity_id,status)` 替代 `(activity_id)`，优化成功团兜底统计 |
| Payment | t_payment_order | `UNIQUE(order_id)` 替代普通 `(order_id)` |
| Refund | t_refund_order | `UNIQUE(order_id)` 替代普通 `(order_id)` |
| Outbox | 三张 mq_outbox | `(status,next_retry_time,create_time,message_id)` |

### 17.2 明确可删除的重复索引候选

```text
Goods sku.idx_sku_spu_id
    已被 UNIQUE(spu_id,spec_signature) 左前缀覆盖

Goods product_sales_event_log.idx_sales_event_order
    已被 UNIQUE(order_id,message_type) 左前缀覆盖

Order/GroupBuy mq_outbox 的 deliver_at 单列索引
    当前没有 Mapper 查询使用
```

### 17.3 不能仅凭静态审查立即删除

```text
订单 user/activity/team/status 索引
支付 channel_order_no 索引
退款 user/status 索引
履约 user/status 索引
库存 quota.sku_id 索引
GroupBuy sku/leader/user/spu 辅助索引
Media owner/usage/status 索引
```

这些可能服务于尚未实现的后台查询或生产排障。

上线前先确认 API 路线；上线后结合 `performance_schema.table_io_waits_summary_by_index_usage` 判断。

---

## 十八、初始化数据策略

当前 10 个关系型服务都没有必须预置的业务数据。

不应该在生产建库脚本中插入：

```text
测试用户
测试商品
测试库存
测试活动
测试优惠券
测试订单
测试支付或退款单
```

真正需要初始化的是数据库基础设施：

```text
创建十个 Database
创建十个最小权限账号
为每个账号授权自己的库
执行该服务唯一完整 DDL
```

以后如果出现真正固定的系统配置，例如：

```text
行政区字典
支付渠道配置引用
系统权限点
不可由运营创建的规则版本
```

再在对应服务 SQL 文件末尾增加独立的“系统种子数据”章节。

种子数据必须：

```text
使用稳定自然键
可重复执行
不得覆盖运营已经修改的值
不得包含密码、密钥和真实手机号
```

AUTO_INCREMENT 表不需要为了“从 1 开始”手工插入占位记录。

---

## 十九、EXPLAIN ANALYZE 验收清单

静态审查只能判断索引结构，不能知道真实选择率。

至少准备以下数据量：

```text
订单和订单明细：10 万至 100 万
Outbox：至少 10 万，其中 SENT 占绝大多数
库存：至少 10 万 SKU
UserCoupon：至少 100 万
TeamMember：至少 100 万
```

重点执行：

```text
1. Goods 当前活动查询
2. Goods 按 SPU 加载 SKU/规格
3. 三个 Outbox 到期扫描
4. Order Process 恢复扫描
5. Inventory 批量 SKU 库存和活动配额
6. GroupBuy 队伍与成员超时扫描
7. GroupBuy 成功团兜底统计
8. User 地址有序列表
9. Marketing 单 SPU 与批量可用券查询
10. Payment/Refund 按 order_id 查询
```

每个执行计划检查：

```text
实际使用的 key
扫描行数和返回行数比例
是否 Using filesort
是否 Using temporary
是否发生全表扫描
实际执行时间
重复执行后的 Buffer Pool 命中效果
```

不要只看普通 `EXPLAIN` 的估算行数，MySQL 8 应使用：

```sql
EXPLAIN ANALYZE ...
```

上线后配合：

```text
慢查询日志
Hikari active/pending/timeout 指标
数据库连接数
InnoDB row lock wait
死锁日志
Outbox 最老 PENDING 时间
对账任务单批耗时
```

---

## 二十、并发验收清单

索引优化不能替代并发正确性测试。

至少验证：

```text
同一手机号并发注册，只产生一个 User
同一用户并发设置默认地址，最终只有一个默认项
同一 orderId 并发创建支付单，只产生一个 PaymentOrder
同一 orderId 并发创建退款单，只产生一个 RefundOrder
退款审批与驳回并发，只允许一个状态转换成功
履约发货与退款并发，不允许后写覆盖合法状态
同一 SKU 并发预留不超卖
同一券并发预留只允许一个订单成功
同一成员支付消息重复消费，团人数只增加一次
同一抽奖 requestId 并发请求，不重复扣奖品库存
Outbox 多实例扫描时允许重复发送但不丢失
```

---

## 二十一、推荐实施顺序

### 第一批：修正确性

```text
1. 一个实例拆十个独立库，并改成独立账号。
2. 补 Order datasource 配置。
3. 修 Inventory t_stock 表名。
4. 补 Refund 四个字段映射。
5. Payment/Refund 增加 UNIQUE(order_id)。
6. Refund/Fulfillment 改状态条件更新。
7. User 默认地址增加事务和同用户串行化。
8. Goods 禁止活动重叠并停止交易数据硬删除。
```

### 第二批：补可靠性

```text
1. Payment 增加 Outbox。
2. Refund 增加 Outbox。
3. Fulfillment 增加 Outbox。
4. 为 Outbox 增加归档、积压监控和重放入口。
```

### 第三批：改扫描和索引

```text
1. 统一三个 Outbox 的 next_retry_time 语义和索引。
2. 收敛 Order Process 超时不变量并简化恢复查询。
3. 给 GroupBuy 超时扫描增加排序和 LIMIT。
4. Marketing 批量券查询改为一条 IN SQL。
5. 补库存、配额和活动统计 update_time。
6. 清理已经确认重复的索引。
```

### 第四批：真实数据验证

```text
构造近似生产数据
→ EXPLAIN ANALYZE
→ 并发压测
→ 开启慢日志
→ 根据结果微调，而不是继续凭感觉加索引
```

---

## 二十二、最终评价

当前项目的数据库基础不是差，而是处于：

```text
业务模型已经成形
可靠性结构已经部分落地
索引基本覆盖主路径
但配置隔离、并发边界和扫描细节还没有完成上线收口
```

最重要的认知是：

```text
唯一约束首先保证业务正确性，然后才提高查询速度。
条件 UPDATE 首先保证并发状态机，然后才谈吞吐。
联合索引必须服务具体 WHERE + ORDER BY，而不是服务字段名称。
同一个 MySQL 实例不妨碍微服务，但同一个 Database 会破坏服务边界。
没有真实数据和 EXPLAIN ANALYZE，不存在所谓绝对最优索引。
```

按照本文顺序完成后，当前单机微服务环境可以在不引入分库分表、读写分离中间件或复杂数据库代理的前提下，获得足够稳定且可迁移到生产的数据库基础。
