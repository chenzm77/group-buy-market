-- 本文件严格根据 Refund 服务 src/main 下的 Java 与 MyBatis Mapper 生成。
-- 注意：RefundOrderPO/领域模型还定义了退货物流与退款时间字段，但当前 Mapper 未读写这些列；
-- 为避免 DDL 掩盖源码缺口，本表仍预留这些列，并明确当前 Mapper 尚不能持久化它们。

CREATE TABLE IF NOT EXISTS t_refund_order (
    id BIGINT NOT NULL COMMENT '退款单主键（号段模式）',
    refund_no VARCHAR(64) NOT NULL COMMENT '退款业务流水号',
    order_id BIGINT NOT NULL COMMENT '关联订单ID',
    user_id BIGINT NOT NULL COMMENT '退款申请用户ID',
    reason VARCHAR(1024) NULL COMMENT '退款申请原因',
    status VARCHAR(32) NOT NULL COMMENT '退款状态：APPLIED、APPROVED、REJECTED、RETURN_SHIPPED、REFUNDING、SUCCESS、FAILED',
    approve_user_id BIGINT NULL COMMENT '审批人用户ID',
    approve_time BIGINT NULL COMMENT '审批时间（Unix秒）',
    reject_reason VARCHAR(1024) NULL COMMENT '退款驳回原因',
    fail_reason VARCHAR(1024) NULL COMMENT '退款执行失败原因',
    return_logistics_company VARCHAR(128) NULL COMMENT '退货物流公司；当前Mapper尚未持久化',
    return_logistics_no VARCHAR(128) NULL COMMENT '退货物流单号；当前Mapper尚未持久化',
    return_ship_time BIGINT NULL COMMENT '用户退货发货时间（Unix秒）；当前Mapper尚未持久化',
    refund_time BIGINT NULL COMMENT '退款完成时间（Unix秒）；当前Mapper尚未持久化',
    create_time BIGINT NOT NULL COMMENT '创建时间（Unix秒）',
    update_time BIGINT NOT NULL COMMENT '最后更新时间（Unix秒）',
    PRIMARY KEY (id),
    UNIQUE KEY uk_refund_no (refund_no),
    KEY idx_refund_order_id (order_id),
    KEY idx_refund_user_status (user_id, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='退款单表';

CREATE TABLE IF NOT EXISTS t_id_segment (
    biz_tag VARCHAR(64) CHARACTER SET ascii NOT NULL COMMENT '号段业务标识',
    max_id BIGINT NOT NULL DEFAULT 0 COMMENT '已经分配出去的最大ID',
    step INT NOT NULL COMMENT '每次分配的号段长度',
    update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '最后分配时间',
    PRIMARY KEY (biz_tag)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='分布式ID号段分配表';

INSERT IGNORE INTO t_id_segment (biz_tag, max_id, step)
VALUES ('refund_order', 0, 1000);
