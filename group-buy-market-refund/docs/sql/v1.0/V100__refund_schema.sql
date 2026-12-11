-- 本文件严格根据 Refund 服务 src/main 下的 Java 与 MyBatis Mapper 生成。

CREATE TABLE IF NOT EXISTS t_refund_order (
    id BIGINT NOT NULL COMMENT '退款单主键（号段模式）',
    refund_no VARCHAR(64) NOT NULL COMMENT '退款业务流水号',
    order_id BIGINT NOT NULL COMMENT '关联订单ID',
    user_id BIGINT NOT NULL COMMENT '退款申请用户ID',
    refund_amount BIGINT NOT NULL COMMENT '整单退款金额（分）',
    refund_type VARCHAR(32) NOT NULL COMMENT '系统退款、发货前退款或退货退款',
    version BIGINT NOT NULL COMMENT '退款状态版本',
    inspection_time BIGINT NULL COMMENT '管理员验收时间',
    inspection_user_id BIGINT NULL COMMENT '验收管理员',
    restock BOOLEAN NULL COMMENT '是否恢复可售库存',
    reason VARCHAR(1024) NULL COMMENT '退款申请原因',
    status VARCHAR(32) NOT NULL COMMENT '退款流程当前状态',
    approve_user_id BIGINT NULL COMMENT '审批人用户ID',
    approve_time BIGINT NULL COMMENT '审批时间（Unix秒）',
    reject_reason VARCHAR(1024) NULL COMMENT '退款驳回原因',
    fail_reason VARCHAR(1024) NULL COMMENT '退款执行失败原因',
    return_logistics_company VARCHAR(128) NULL COMMENT '退货物流公司',
    return_logistics_no VARCHAR(128) NULL COMMENT '退货物流单号',
    return_ship_time BIGINT NULL COMMENT '用户退货发货时间（Unix秒）',
    refund_time BIGINT NULL COMMENT '退款完成时间（Unix秒）',
    create_time BIGINT NOT NULL COMMENT '创建时间（Unix秒）',
    update_time BIGINT NOT NULL COMMENT '最后更新时间（Unix秒）',
    PRIMARY KEY (id),
    UNIQUE KEY uk_refund_no (refund_no),
    UNIQUE KEY uk_refund_order_id (order_id),
    KEY idx_refund_user_status (user_id, status),
    KEY idx_refund_status_time (status, create_time, id),
    KEY idx_refund_processing_age (status, update_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='退款单表';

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
    UNIQUE KEY uk_refund_outbox_dedup (message_type, dedup_key),
    KEY idx_refund_outbox_pending (status, next_retry_time, create_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Refund可靠消息出站表';

CREATE TABLE IF NOT EXISTS t_id_segment (
    biz_tag VARCHAR(64) CHARACTER SET ascii NOT NULL COMMENT '号段业务标识',
    max_id BIGINT NOT NULL DEFAULT 0 COMMENT '已经分配出去的最大ID',
    step INT NOT NULL COMMENT '每次分配的号段长度',
    update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '最后分配时间',
    PRIMARY KEY (biz_tag)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='分布式ID号段分配表';

INSERT IGNORE INTO t_id_segment (biz_tag, max_id, step)
VALUES ('refund_order', 0, 1000);
