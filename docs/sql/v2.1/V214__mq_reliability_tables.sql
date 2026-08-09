-- v2.1 阶段 6：MQ 可靠发布与消费幂等表（同构，各服务按自身前缀建表）
-- 设计依据：group-buy-market-v2.1-MQ通信与契约全景.md §8.1 / §8.2
--
-- 生产端 mq_publish_record：RocketMQ 事务消息回查与多消息扇出修复账本。
--   业务主路径由 sendMessageInTransaction 提交，回查只读本地发布记录，禁止回查时重执行业务；
--   定时对账扫描"业务已完成但预期消息未确认"并以原 messageId 重发。
-- 消费端 mq_consume_log：唯一键 (consumer_group, message_id) 保证消息级幂等；
--   RECEIVED → PROCESSING → SUCCESS / RETRYABLE_FAILED / DEAD。

-- ============ 生产端：mq_publish_record（以 order 服务为例，其他服务同构改前缀） ============
CREATE TABLE IF NOT EXISTS mq_publish_record (
  message_id VARCHAR(64) NOT NULL COMMENT '全局唯一；重试同一逻辑消息必须复用原 messageId',
  message_type VARCHAR(64) NOT NULL COMMENT '与 Tag 一致，如 OrderReadyToShip',
  schema_version INT NOT NULL DEFAULT 1,
  topic VARCHAR(128) NOT NULL,
  tag VARCHAR(64) NOT NULL,
  business_key VARCHAR(128) NULL COMMENT 'orderId/teamId/spuId 等，用于排查',
  payload_json TEXT NOT NULL,
  publish_status VARCHAR(16) NOT NULL COMMENT 'INIT/SENT/CONFIRMED/FAILED',
  retry_count INT NOT NULL DEFAULT 0,
  next_retry_time BIGINT NULL COMMENT 'epoch 秒',
  last_error VARCHAR(1000) NULL,
  create_time BIGINT NOT NULL,
  update_time BIGINT NOT NULL,
  PRIMARY KEY (message_id),
  KEY idx_publish_scan (publish_status, next_retry_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- ============ 消费端：mq_consume_log（以 order 服务为例，其他服务同构改前缀） ============
CREATE TABLE IF NOT EXISTS mq_consume_log (
  id BIGINT PRIMARY KEY AUTO_INCREMENT,
  consumer_group VARCHAR(128) NOT NULL COMMENT '消费组，如 order-payment-succeeded-v1',
  message_id VARCHAR(64) NOT NULL,
  message_type VARCHAR(64) NOT NULL,
  consume_status VARCHAR(16) NOT NULL COMMENT 'RECEIVED/PROCESSING/SUCCESS/RETRYABLE_FAILED/DEAD',
  last_error VARCHAR(1000) NULL,
  create_time BIGINT NOT NULL,
  update_time BIGINT NOT NULL,
  UNIQUE KEY uk_consume_log (consumer_group, message_id),
  KEY idx_consume_scan (consume_status, update_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- ============ 校验 SQL ============
-- 1. 消费幂等：同一 (consumer_group, message_id) 不允许出现 SUCCESS 后再次出现 RECEIVED
--    SELECT consumer_group, message_id, COUNT(*) FROM mq_consume_log GROUP BY consumer_group, message_id HAVING COUNT(*) > 1;
-- 2. 发布积压：长期 INIT/PROCESSING 的发布记录
--    SELECT * FROM mq_publish_record WHERE publish_status IN ('INIT','SENT') AND next_retry_time < UNIX_TIMESTAMP();
