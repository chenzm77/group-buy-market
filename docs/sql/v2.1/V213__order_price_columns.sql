-- v2.1 阶段 5-A：订单权威计价列
-- 金额单位均为分；新代码以 payable_amount 为权威，amount 保留为兼容镜像（= payable_amount）。
ALTER TABLE t_order
  ADD COLUMN IF NOT EXISTS original_amount BIGINT NULL COMMENT '商品原价小计，分',
  ADD COLUMN IF NOT EXISTS activity_discount_amount BIGINT NOT NULL DEFAULT 0 COMMENT '活动优惠，分',
  ADD COLUMN IF NOT EXISTS coupon_discount_amount BIGINT NOT NULL DEFAULT 0 COMMENT '券优惠，分',
  ADD COLUMN IF NOT EXISTS payable_amount BIGINT NULL COMMENT '最终应付，分',
  ADD COLUMN IF NOT EXISTS price_rule_version VARCHAR(32) NULL COMMENT '计价规则版本',
  ADD COLUMN IF NOT EXISTS price_snapshot_json TEXT NULL COMMENT '价格快照 JSON（PriceSnapshot）',
  ADD COLUMN IF NOT EXISTS version BIGINT NOT NULL DEFAULT 0 COMMENT '乐观锁版本';

-- 回填：历史订单 original_amount=amount、payable_amount=amount，两个优惠为 0
UPDATE t_order
   SET original_amount = COALESCE(original_amount, amount),
       payable_amount = COALESCE(payable_amount, amount)
 WHERE original_amount IS NULL OR payable_amount IS NULL;

-- 校验 SQL：
-- 1. 无 payable_amount 缺失：SELECT COUNT(*) FROM t_order WHERE payable_amount IS NULL;
-- 2. amount 与 payable_amount 不一致（迁移期应仅存在于异常数据）：
--    SELECT id, amount, payable_amount FROM t_order WHERE amount IS NOT NULL AND payable_amount IS NOT NULL AND amount != payable_amount;
