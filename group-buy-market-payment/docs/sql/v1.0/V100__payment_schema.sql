-- 本文件严格根据 Payment 服务 src/main 下的 Java 与 MyBatis Mapper 生成。

CREATE TABLE IF NOT EXISTS t_payment_order (
    id BIGINT NOT NULL COMMENT '支付单主键（号段模式）',
    order_id BIGINT NOT NULL COMMENT '关联订单ID',
    payment_no VARCHAR(64) NOT NULL COMMENT '支付业务流水号',
    pay_form LONGTEXT NULL COMMENT '支付渠道返回的支付表单内容',
    pay_url VARCHAR(2048) NULL COMMENT '支付渠道返回的支付地址',
    channel VARCHAR(32) NULL COMMENT '支付渠道，如ALIPAY',
    amount BIGINT NOT NULL COMMENT '支付金额（分）',
    subject VARCHAR(255) NOT NULL COMMENT '支付主题',
    status VARCHAR(32) NOT NULL COMMENT '支付状态：INIT、PAYING、SUCCESS、FAILED、CLOSED、REFUNDING、REFUNDED',
    channel_order_no VARCHAR(128) NULL COMMENT '第三方支付渠道流水号',
    channel_response LONGTEXT NULL COMMENT '第三方支付渠道原始响应',
    callback_time BIGINT NULL COMMENT '支付回调时间（Unix秒）',
    create_time BIGINT NOT NULL COMMENT '创建时间（Unix秒）',
    update_time BIGINT NOT NULL COMMENT '最后更新时间（Unix秒）',
    PRIMARY KEY (id),
    UNIQUE KEY uk_payment_no (payment_no),
    KEY idx_payment_order_id (order_id),
    KEY idx_payment_channel_order_no (channel_order_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='支付单表';

CREATE TABLE IF NOT EXISTS t_id_segment (
    biz_tag VARCHAR(64) CHARACTER SET ascii NOT NULL COMMENT '号段业务标识',
    max_id BIGINT NOT NULL DEFAULT 0 COMMENT '已经分配出去的最大ID',
    step INT NOT NULL COMMENT '每次分配的号段长度',
    update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '最后分配时间',
    PRIMARY KEY (biz_tag)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='分布式ID号段分配表';

INSERT IGNORE INTO t_id_segment (biz_tag, max_id, step)
VALUES ('payment_order', 0, 1000);
