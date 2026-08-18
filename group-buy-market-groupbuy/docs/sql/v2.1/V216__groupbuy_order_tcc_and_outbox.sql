-- v2.1 阶段 M1/M4：Groupbuy 创建链路 TCC + 本地 Outbox
-- 设计依据：创建订单链路TCC全量更新Coding文档.md §12
--
-- 旧表保留不 DROP。旧成员 request_id 留追踪，不做新幂等。

-- ============ 1. 订单级团 TCC 分支表 ============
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

-- ============ 2. TeamMember 调整（additive） ============
ALTER TABLE t_group_team_member
  MODIFY COLUMN order_id BIGINT NULL,
  ADD COLUMN IF NOT EXISTS version BIGINT NOT NULL DEFAULT 0;

-- 执行本迁移前必须先确认非 NULL order_id 没有重复；MySQL UNIQUE 允许保留多条 NULL 旧记录。
-- SELECT order_id, COUNT(*) FROM t_group_team_member
-- WHERE order_id IS NOT NULL GROUP BY order_id HAVING COUNT(*) > 1;
ALTER TABLE t_group_team_member
  ADD UNIQUE KEY uk_team_member_order (order_id);

-- ============ 3. GroupTeam 调整（additive） ============
ALTER TABLE t_group_team
  MODIFY COLUMN sku_id BIGINT NULL,
  MODIFY COLUMN expire_time BIGINT NULL,
  ADD COLUMN IF NOT EXISTS spu_id BIGINT NULL,
  ADD COLUMN IF NOT EXISTS version BIGINT NOT NULL DEFAULT 0;

-- ============ 4. 活动统计最小业务事件表（统计增量幂等依据，非通用 Inbox） ============
CREATE TABLE IF NOT EXISTS t_group_activity_projection_event (
  id            BIGINT NOT NULL AUTO_INCREMENT,
  event_type    VARCHAR(64) NOT NULL,
  business_id   VARCHAR(64) NOT NULL,
  create_time   BIGINT NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_group_activity_projection_event (event_type, business_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- ============ 5. Groupbuy 本地 Outbox（同 Order 语义，独立实现） ============
CREATE TABLE IF NOT EXISTS mq_outbox (
  message_id       VARCHAR(64)  NOT NULL,
  message_type     VARCHAR(64)  NOT NULL,
  schema_version   INT          NOT NULL DEFAULT 1,
  topic            VARCHAR(128) NOT NULL,
  tag              VARCHAR(64)  NOT NULL,
  source_service   VARCHAR(32)  NOT NULL,
  business_key     VARCHAR(128) NULL,
  dedup_key        VARCHAR(160) NULL,
  sharding_key     VARCHAR(128) NULL,
  payload_json     TEXT         NOT NULL,
  deliver_at       BIGINT       NULL COMMENT 'epoch 秒；NULL 表示立即消息',
  status           VARCHAR(16)  NOT NULL COMMENT 'PENDING/SENT',
  retry_count      INT          NOT NULL DEFAULT 0,
  next_retry_time  BIGINT       NULL COMMENT 'epoch 秒',
  last_error       VARCHAR(1000) NULL,
  create_time      BIGINT       NOT NULL,
  update_time      BIGINT       NOT NULL,
  sent_time        BIGINT       NULL,
  PRIMARY KEY (message_id),
  UNIQUE KEY uk_outbox_dedup (message_type, dedup_key),
  KEY idx_outbox_scan (status, next_retry_time, create_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- ============ 校验 SQL ============
-- 1. 切换前无长期 PENDING_ORDER 且没有 orderId 的旧成员
--    SELECT COUNT(*) FROM t_group_team_member WHERE status='PENDING_ORDER' AND order_id IS NULL;
-- 2. 一单一团分支唯一
--    SELECT order_id, COUNT(*) FROM t_group_order_reservation GROUP BY order_id HAVING COUNT(*) > 1;
