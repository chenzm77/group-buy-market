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
    status VARCHAR(32) NOT NULL COMMENT '支付状态：INIT、PAYING、CLOSING、SUCCESS、FAILED、CLOSED、REFUNDING、REFUNDED、REFUND_FAILED、REFUND_REVIEW',
    channel_order_no VARCHAR(128) NULL COMMENT '第三方支付渠道流水号',
    channel_response LONGTEXT NULL COMMENT '第三方支付渠道原始响应',
    callback_time BIGINT NULL COMMENT '支付回调时间（Unix秒）',
    payment_deadline_at BIGINT NOT NULL COMMENT '订单支付截止时间（Unix毫秒）',
    paid_at BIGINT NULL COMMENT '渠道实际付款时间（Unix毫秒）',
    next_query_at BIGINT NULL COMMENT '下次查单时间（Unix毫秒）',
    query_count INT NOT NULL DEFAULT 0,
    refund_version BIGINT NOT NULL DEFAULT 0 COMMENT '退款执行版本',
    refund_no VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NULL COMMENT '资金退款请求号',
    refund_source VARCHAR(16) CHARACTER SET ascii COLLATE ascii_bin NULL COMMENT '退款来源：ORDER 或 AFTER_SALES',
    refund_reason VARCHAR(1024) NULL COMMENT '退款原因',
    refunded_at BIGINT NULL COMMENT '退款确认时间（Unix毫秒）',
    next_refund_retry_at BIGINT NULL COMMENT '下次退款恢复时间（Unix毫秒）',
    refund_retry_count INT NOT NULL DEFAULT 0,
    refund_review_reason VARCHAR(32) NULL COMMENT '核对原因 RESULT_UNKNOWN 或 AMOUNT_MISMATCH',
    create_time BIGINT NOT NULL COMMENT '创建时间（Unix秒）',
    update_time BIGINT NOT NULL COMMENT '最后更新时间（Unix秒）',
    PRIMARY KEY (id),
    UNIQUE KEY uk_payment_no (payment_no),
    UNIQUE KEY uk_payment_order_id (order_id),
    UNIQUE KEY uk_payment_refund_no (refund_no),
    KEY idx_payment_query_due (status, next_query_at, order_id),
    KEY idx_payment_review (status, order_id),
    KEY idx_payment_refund_due (status, next_refund_retry_at, order_id),
    KEY idx_payment_channel_order_no (channel_order_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='支付单表';

CREATE TABLE IF NOT EXISTS mq_outbox (
    message_id VARCHAR(128) NOT NULL COMMENT '消息唯一ID',
    message_type VARCHAR(64) NOT NULL COMMENT '消息类型',
    topic VARCHAR(128) NOT NULL COMMENT 'RocketMQ Topic',
    tag VARCHAR(64) NULL COMMENT 'RocketMQ Tag',
    source_service VARCHAR(64) NOT NULL COMMENT '消息来源服务',
    business_key VARCHAR(128) NULL COMMENT '消息关联业务键',
    dedup_key VARCHAR(255) NULL COMMENT '业务去重键',
    sharding_key VARCHAR(128) NULL COMMENT '顺序或分片键',
    payload_json LONGTEXT NOT NULL COMMENT '消息负载JSON',
    trace_parent VARCHAR(512) NULL COMMENT '写入消息时的W3C traceparent，发送前恢复父上下文',
    trace_state VARCHAR(512) NULL COMMENT '写入消息时的W3C tracestate，可为空',
    status VARCHAR(32) NOT NULL COMMENT '投递状态：PENDING、SENT',
    retry_count INT NOT NULL DEFAULT 0 COMMENT '已重试次数',
    next_retry_time BIGINT NULL COMMENT '下次重试时间（源码传入的时间戳）',
    last_error TEXT NULL COMMENT '最后一次投递错误',
    create_time BIGINT NOT NULL COMMENT '创建时间（Unix秒）',
    update_time BIGINT NOT NULL COMMENT '最后更新时间（Unix秒）',
    sent_time BIGINT NULL COMMENT '发送成功时间（Unix秒）',
    PRIMARY KEY (message_id),
    UNIQUE KEY uk_payment_outbox_dedup (message_type, dedup_key),
    KEY idx_payment_outbox_pending (status, next_retry_time, create_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Payment可靠消息出站表';

CREATE TABLE IF NOT EXISTS t_id_segment (
    biz_tag VARCHAR(64) CHARACTER SET ascii NOT NULL COMMENT '号段业务标识',
    max_id BIGINT NOT NULL DEFAULT 0 COMMENT '已经分配出去的最大ID',
    step INT NOT NULL COMMENT '每次分配的号段长度',
    update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '最后分配时间',
    PRIMARY KEY (biz_tag)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='分布式ID号段分配表';

INSERT IGNORE INTO t_id_segment (biz_tag, max_id, step)
VALUES ('payment_order', 0, 1000);
