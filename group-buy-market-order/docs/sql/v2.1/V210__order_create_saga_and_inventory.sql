-- v2.1 阶段 1：订单创建 Saga 表
CREATE TABLE IF NOT EXISTS t_order_create_saga (
                                                                     id BIGINT PRIMARY KEY AUTO_INCREMENT,
                                                                     request_id VARCHAR(64) NOT NULL,
    order_id BIGINT NULL,
    user_id BIGINT NOT NULL,
    order_type VARCHAR(32) NOT NULL,
    order_inventory_id BIGINT NULL,
    team_id BIGINT NULL,
    team_member_id BIGINT NULL,
    user_coupon_id BIGINT NULL,
    current_phase VARCHAR(32) NOT NULL,
    saga_status VARCHAR(32) NOT NULL,
    request_fingerprint VARCHAR(128) NOT NULL,
    last_error VARCHAR(1000) NULL,
    retry_count INT NOT NULL DEFAULT 0,
    version BIGINT NOT NULL DEFAULT 0,
  create_time BIGINT NOT NULL,
  update_time BIGINT NOT NULL,
  UNIQUE KEY uk_order_create_saga_request (request_id),
  KEY idx_order_create_saga_retry (saga_status, current_phase)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- v2.1 阶段 1：订单表新增内部创建态列（CREATING/CREATE_FAILED 为状态值，无需新列）
-- t_order_inventory 补齐预留超时/版本/唯一键（仅当不存在时执行）
ALTER TABLE t_order_inventory
  ADD COLUMN IF NOT EXISTS reservation_expire_time BIGINT NULL,
  ADD COLUMN IF NOT EXISTS version BIGINT NOT NULL DEFAULT 0;

-- 校验 SQL：一个 requestId 最多一个有效订单
-- SELECT request_id, COUNT(*) FROM t_order WHERE status IN ('CREATED','WAIT_GROUP','WAIT_SHIP','SHIPPED','ARRIVED','RECEIVED','REFUNDING','REFUNDED') GROUP BY request_id HAVING COUNT(*) > 1;
