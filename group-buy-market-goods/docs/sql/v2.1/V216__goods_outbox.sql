-- Goods 本地 Outbox：业务变化与待发送集成消息在同一个本地事务提交。
CREATE TABLE IF NOT EXISTS mq_outbox (
  message_id       VARCHAR(64)   NOT NULL,
  message_type     VARCHAR(64)   NOT NULL,
  schema_version   INT           NOT NULL DEFAULT 1,
  topic            VARCHAR(128)  NOT NULL,
  tag              VARCHAR(64)   NOT NULL,
  source_service   VARCHAR(32)   NOT NULL,
  business_key     VARCHAR(128)  NULL,
  dedup_key        VARCHAR(160)  NULL,
  sharding_key     VARCHAR(128)  NULL,
  payload_json     TEXT          NOT NULL,
  status           VARCHAR(16)   NOT NULL COMMENT 'PENDING/SENT',
  retry_count      INT           NOT NULL DEFAULT 0,
  next_retry_time  BIGINT        NULL COMMENT 'epoch 秒',
  last_error       VARCHAR(1000) NULL,
  create_time      BIGINT        NOT NULL,
  update_time      BIGINT        NOT NULL,
  sent_time        BIGINT        NULL,
  PRIMARY KEY (message_id),
  UNIQUE KEY uk_outbox_dedup (message_type, dedup_key),
  KEY idx_outbox_scan (status, next_retry_time, create_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
