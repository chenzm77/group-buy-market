-- v2.1 阶段 O1：Order 事务性 Outbox 表
-- 设计依据：Order-Service-MQ完整更新Coding文档.md §三
--
-- 语义：订单业务状态与待发消息在同一个本地事务提交（Outbox 与 t_order 同一数据源）；
--   事务提交后立即尝试发送；后台扫描补发仍为 PENDING 的消息。
--   message_id 由生产服务生成，重试不变；status 只保留 PENDING/SENT。
--   dedup_key 仅用于"一次业务状态变化只能产生一次"的消息；普通多次消息可为 NULL
--   （MySQL 唯一索引允许多个 NULL，不要用空字符串代替无 dedup key）。
--   mq_publish_record / mq_consume_log 旧表保留，本次只停止读写，不做 DROP。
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
-- 1. 业务状态提交但消息滞留：长期 PENDING 的 Outbox
--    SELECT * FROM mq_outbox WHERE status = 'PENDING'
--      AND (next_retry_time IS NULL OR next_retry_time < UNIX_TIMESTAMP())
--      ORDER BY create_time ASC LIMIT 100;
-- 2. 同一 (message_type, dedup_key) 不允许两条（唯一索引保证，此处为监控用）
--    SELECT message_type, dedup_key, COUNT(*) FROM mq_outbox
--      WHERE dedup_key IS NOT NULL GROUP BY message_type, dedup_key HAVING COUNT(*) > 1;
