-- v2.1 阶段 4：Marketing 券与抽奖
CREATE TABLE IF NOT EXISTS coupon_template (
  template_id BIGINT PRIMARY KEY AUTO_INCREMENT,
  spu_id BIGINT NOT NULL,
  discount_amount BIGINT NOT NULL,
  effective_type VARCHAR(32) NOT NULL DEFAULT 'AFTER_RECEIVE',
  valid_from BIGINT NULL,
  valid_until BIGINT NULL,
  valid_duration_seconds BIGINT NULL,
  issue_total BIGINT NOT NULL DEFAULT 0,
  issued_count BIGINT NOT NULL DEFAULT 0,
  per_user_limit INT NOT NULL DEFAULT 0,
  status VARCHAR(32) NOT NULL DEFAULT 'DRAFT',
  version BIGINT NOT NULL DEFAULT 0,
  create_time BIGINT NOT NULL,
  update_time BIGINT NOT NULL,
  KEY idx_coupon_template_spu (spu_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS user_coupon (
  user_coupon_id BIGINT PRIMARY KEY AUTO_INCREMENT,
  template_id BIGINT NOT NULL,
  user_id BIGINT NOT NULL,
  spu_id BIGINT NOT NULL,
  discount_amount_snapshot BIGINT NOT NULL,
  status VARCHAR(32) NOT NULL DEFAULT 'AVAILABLE',
  received_at BIGINT NOT NULL,
  valid_from BIGINT NOT NULL,
  valid_until BIGINT NOT NULL,
  reservation_request_id VARCHAR(64) NULL,
  reservation_expire_time BIGINT NULL,
  lock_order_id BIGINT NULL,
  used_order_id BIGINT NULL,
  restore_refund_id VARCHAR(64) NULL,
  version BIGINT NOT NULL DEFAULT 0,
  create_time BIGINT NOT NULL,
  update_time BIGINT NOT NULL,
  UNIQUE KEY uk_coupon_reservation (reservation_request_id),
  KEY idx_coupon_user_spu_status (user_id, spu_id, status),
  KEY idx_coupon_status_expire (status, reservation_expire_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS lottery_activity (
  activity_id BIGINT PRIMARY KEY AUTO_INCREMENT,
  name VARCHAR(128) NOT NULL,
  start_time BIGINT NOT NULL,
  end_time BIGINT NOT NULL,
  status VARCHAR(32) NOT NULL DEFAULT 'ACTIVE',
  daily_draw_limit INT NOT NULL DEFAULT 0,
  total_draw_limit INT NOT NULL DEFAULT 0,
  eligibility_rule_json TEXT NULL,
  version BIGINT NOT NULL DEFAULT 0,
  create_time BIGINT NOT NULL,
  update_time BIGINT NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS lottery_prize (
  prize_id BIGINT PRIMARY KEY AUTO_INCREMENT,
  activity_id BIGINT NOT NULL,
  prize_type VARCHAR(32) NOT NULL,
  prize_ref_id BIGINT NULL,
  weight INT NOT NULL DEFAULT 0,
  total_stock BIGINT NOT NULL DEFAULT 0,
  available_stock BIGINT NOT NULL DEFAULT 0,
  status VARCHAR(32) NOT NULL DEFAULT 'ACTIVE',
  version BIGINT NOT NULL DEFAULT 0,
  KEY idx_prize_activity (activity_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS draw_record (
  draw_id BIGINT PRIMARY KEY AUTO_INCREMENT,
  request_id VARCHAR(64) NOT NULL,
  activity_id BIGINT NOT NULL,
  user_id BIGINT NOT NULL,
  prize_id BIGINT NULL,
  result VARCHAR(32) NOT NULL,
  random_value VARCHAR(64) NULL,
  user_coupon_id BIGINT NULL,
  create_time BIGINT NOT NULL,
  UNIQUE KEY uk_draw_request (request_id),
  KEY idx_draw_activity_user_time (activity_id, user_id, create_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
