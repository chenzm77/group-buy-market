-- v2.1 阶段 M1/M5：Order 创建链路 TCC + 多 SKU 表
-- 设计依据：创建订单链路TCC全量更新Coding文档.md §4/§5/§6
--
-- 旧表旧列本次不做破坏性 DROP。t_order_create_saga 保留为历史，切换后运行时零引用。

-- ============ 1. orderId 数据库 ID 分配器（Try 前生成，orderId 永不变化） ============
CREATE TABLE IF NOT EXISTS t_order_id_alloc (
  order_id        BIGINT NOT NULL AUTO_INCREMENT,
  allocation_key  VARCHAR(64) NOT NULL,
  create_time     BIGINT NOT NULL,
  PRIMARY KEY (order_id),
  UNIQUE KEY uk_order_id_alloc_key (allocation_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 把存量 t_order 的 id 迁移进分配器，保证新订单不撞已有订单 id
INSERT IGNORE INTO t_order_id_alloc(order_id, allocation_key, create_time)
SELECT id, CONCAT('LEGACY:', id), COALESCE(create_time, UNIX_TIMESTAMP())
FROM t_order;

-- ============ 2. 创建流程表（全局决策方：TRYING/COMMITTED/ABORTED + 租约） ============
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

-- ============ 3. 订单明细表（多 SKU；一单一 SPU、多 SKU、同 SKU 合并） ============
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

-- ============ 4. t_order 兼容调整（additive，不 DROP） ============
-- sku_id/quantity 改为可空旧列；新订单统一写 NULL，不写半真镜像。amount 继续镜像 payable_amount。
-- 若列非空，则放宽为可空（MySQL 8：MODIFY 前需先满足当前数据唯一约束不冲突）。
ALTER TABLE t_order
  MODIFY COLUMN sku_id BIGINT NULL,
  MODIFY COLUMN quantity INT NULL;

-- ============ 校验 SQL ============
-- 1. 同一 requestId 只允许一个创建流程
--    SELECT request_id, COUNT(*) FROM t_order_create_process GROUP BY request_id HAVING COUNT(*) > 1;
-- 2. 同一 orderId 只允许一个创建流程
--    SELECT order_id, COUNT(*) FROM t_order_create_process GROUP BY order_id HAVING COUNT(*) > 1;
-- 3. 订单明细唯一
--    SELECT order_id, sku_id, COUNT(*) FROM t_order_item GROUP BY order_id, sku_id HAVING COUNT(*) > 1;
