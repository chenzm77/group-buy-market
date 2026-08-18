-- v2.1 阶段 M1/M3：Marketing 创建链路 TCC
-- 设计依据：创建订单链路TCC全量更新Coding文档.md §11
--
-- 旧 reservation_request_id 保留兼容，新逻辑不再写入。旧 RESERVING 只有 requestId、没有 orderId
-- 的券在切换前释放，不能猜新 orderId。旧表保留不 DROP。

-- ============ 1. 订单级券 TCC 分支表 ============
CREATE TABLE IF NOT EXISTS t_order_coupon (
  id                        BIGINT NOT NULL AUTO_INCREMENT,
  order_id                  BIGINT NOT NULL,
  user_coupon_id            BIGINT NULL,
  user_id                   BIGINT NULL,
  spu_id                    BIGINT NULL,
  discount_amount_snapshot  BIGINT NULL,
  resource_fingerprint      VARCHAR(64) NULL,
  status                    VARCHAR(32) NOT NULL,
  cancel_reason             VARCHAR(128) NULL,
  restore_refund_id         VARCHAR(64) NULL,
  version                   BIGINT NOT NULL DEFAULT 0,
  create_time               BIGINT NOT NULL,
  update_time               BIGINT NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_order_coupon_order (order_id),
  KEY idx_order_coupon_user_coupon (user_coupon_id),
  KEY idx_order_coupon_status_time (status, update_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- ============ 2. user_coupon 新增 orderId 关联 ============
ALTER TABLE user_coupon
  ADD COLUMN IF NOT EXISTS reservation_order_id BIGINT NULL;

-- ============ 校验 SQL ============
-- 1. 切换前无只有 requestId、没有 orderId 的 RESERVING
--    SELECT COUNT(*) FROM user_coupon WHERE status='RESERVING' AND reservation_order_id IS NULL;
-- 2. 一单一券分支唯一
--    SELECT order_id, COUNT(*) FROM t_order_coupon GROUP BY order_id HAVING COUNT(*) > 1;
