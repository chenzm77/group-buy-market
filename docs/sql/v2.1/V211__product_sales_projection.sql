-- v2.1 阶段 3：销量投影
CREATE TABLE IF NOT EXISTS product_sales_stats (
  spu_id BIGINT PRIMARY KEY,
  effective_sale_quantity BIGINT NOT NULL DEFAULT 0,
  refunded_quantity BIGINT NOT NULL DEFAULT 0,
  version BIGINT NOT NULL DEFAULT 0,
  update_time BIGINT NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS product_sales_event_log (
  event_id VARCHAR(64) PRIMARY KEY,
  message_type VARCHAR(64) NOT NULL,
  order_id BIGINT NOT NULL,
  spu_id BIGINT NOT NULL,
  create_time BIGINT NOT NULL,
  UNIQUE KEY uk_sales_order_type (order_id, message_type)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 校验 SQL：net = max(0, effective - refunded)
-- SELECT spu_id, effective_sale_quantity, refunded_quantity,
--        (CASE WHEN effective_sale_quantity - refunded_quantity < 0 THEN 0
--              ELSE effective_sale_quantity - refunded_quantity END) AS net
-- FROM product_sales_stats;
