-- v2.1 阶段 M1/M2：Inventory 创建链路 TCC
-- 设计依据：创建订单链路TCC全量更新Coding文档.md §10
--
-- 旧状态 LOCK_PROCESSING/LOCKED/CONFIRMED/COMPENSATED/FAILED 不再写入；旧表保留。
-- 旧数据迁移顺序（切换前）：
--   1) 旧 sku_id/quantity 回填一条 t_order_inventory_item；
--   2) 旧 LOCK_PROCESSING 在切换前完成或释放，不能猜 orderId；
--   3) 有 orderId 的状态映射：LOCKED->ORDER_CONFIRMED，CONFIRMED->SOLD，RELEASED/REFUNDED 不变，COMPENSATED/FAILED->CREATION_CANCELLED；
--   4) requestId 保留但新代码零查询；停止旧写入后再做状态迁移；
--   5) 迁移完成、无重复 order_id 后再加 uk_order_inventory_order。

-- ============ 1. 订单库存明细（多 SKU；一单一 SPU、多 SKU） ============
CREATE TABLE IF NOT EXISTS t_order_inventory_item (
  id                  BIGINT NOT NULL AUTO_INCREMENT,
  order_inventory_id  BIGINT NOT NULL,
  sku_id              BIGINT NOT NULL,
  quantity            INT NOT NULL,
  create_time         BIGINT NOT NULL,
  update_time         BIGINT NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_order_inventory_item_sku (order_inventory_id, sku_id),
  KEY idx_order_inventory_item_sku (sku_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- ============ 2. t_order_inventory 目标字段（additive） ============
ALTER TABLE t_order_inventory
  ADD COLUMN IF NOT EXISTS spu_id BIGINT NULL,
  ADD COLUMN IF NOT EXISTS resource_fingerprint VARCHAR(64) NULL,
  ADD COLUMN IF NOT EXISTS cancel_reason VARCHAR(128) NULL,
  ADD COLUMN IF NOT EXISTS refund_id VARCHAR(64) NULL,
  ADD COLUMN IF NOT EXISTS version BIGINT NOT NULL DEFAULT 0,
  MODIFY COLUMN request_id VARCHAR(64) NULL,
  MODIFY COLUMN sku_id BIGINT NULL,
  MODIFY COLUMN quantity INT NULL;

-- 执行本迁移前必须确认非 NULL order_id 没有重复；UNIQUE 允许保留待清理的 NULL 旧记录。
-- SELECT order_id, COUNT(*) FROM t_order_inventory
-- WHERE order_id IS NOT NULL GROUP BY order_id HAVING COUNT(*) > 1;
ALTER TABLE t_order_inventory
  ADD UNIQUE KEY uk_order_inventory_order (order_id),
  ADD KEY idx_order_inventory_status_time (status, create_time);

-- ============ 校验 SQL ============
-- 1. 无长期 LOCK_PROCESSING（切换前）
--    SELECT COUNT(*) FROM t_order_inventory WHERE status = 'LOCK_PROCESSING';
-- 2. 新订单总表唯一
--    SELECT order_id, COUNT(*) FROM t_order_inventory GROUP BY order_id HAVING COUNT(*) > 1;
