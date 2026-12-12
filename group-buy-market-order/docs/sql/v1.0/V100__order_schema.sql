-- 本文件严格根据 Order 服务 src/main 下的 Java 与 MyBatis Mapper 生成。
-- 不引入源码未表达的跨服务外键。

CREATE TABLE IF NOT EXISTS t_id_segment (
    biz_tag VARCHAR(64) CHARACTER SET ascii NOT NULL COMMENT '号段业务标识',
    max_id BIGINT NOT NULL DEFAULT 0 COMMENT '已经分配出去的最大ID',
    step INT NOT NULL COMMENT '每次分配的号段长度',
    update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '最后分配时间',
    PRIMARY KEY (biz_tag)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='分布式ID号段分配表';

INSERT IGNORE INTO t_id_segment (biz_tag, max_id, step)
VALUES ('order', 0, 1000);

CREATE TABLE IF NOT EXISTS t_order (
    id BIGINT NOT NULL COMMENT '订单主键（号段模式）',
    order_no CHAR(32) CHARACTER SET ascii NOT NULL COMMENT '对外订单号（UUID v4，无连字符）',
    request_id VARCHAR(128) NOT NULL COMMENT '下单请求幂等ID',
    user_id BIGINT NOT NULL COMMENT '下单用户ID',
    order_type VARCHAR(32) NOT NULL COMMENT '订单类型：NORMAL、GROUP_BUY',
    spu_id BIGINT NOT NULL COMMENT '商品SPU ID',
    sku_id BIGINT NULL COMMENT '旧版单SKU镜像；多SKU订单为空，以订单明细为准',
    activity_id BIGINT NULL COMMENT '活动ID，普通订单可为空',
    team_id BIGINT NULL COMMENT '拼团队伍ID，普通订单可为空',
    team_member_id BIGINT NULL COMMENT '拼团成员ID，普通订单可为空',
    payment_deadline_at BIGINT NULL COMMENT '支付截止时间（Unix毫秒）',
    quantity INT NULL COMMENT '旧版单SKU数量镜像；多SKU订单为空，以订单明细为准',
    amount BIGINT NOT NULL COMMENT '兼容订单总金额字段（分）',
    original_amount BIGINT NOT NULL COMMENT '优惠前原始金额（分）',
    activity_discount_amount BIGINT NOT NULL DEFAULT 0 COMMENT '活动优惠金额（分）',
    coupon_discount_amount BIGINT NOT NULL DEFAULT 0 COMMENT '优惠券优惠金额（分）',
    payable_amount BIGINT NOT NULL COMMENT '最终应付金额（分）',
    price_rule_version VARCHAR(64) NOT NULL COMMENT '定价规则版本',
    price_snapshot_json LONGTEXT NOT NULL COMMENT '订单价格计算快照JSON',
    version BIGINT NOT NULL DEFAULT 0 COMMENT '订单版本号',
    address_snapshot_json JSON NOT NULL COMMENT '冻结的收货地址',
    after_sales_status VARCHAR(32) NOT NULL DEFAULT 'NONE' COMMENT '售后进度',
    refund_version BIGINT NOT NULL DEFAULT 0 COMMENT '已投影的售后版本',
    system_refund_status VARCHAR(32) NOT NULL DEFAULT 'NONE' COMMENT '系统退款状态：NONE、REFUNDING、REFUNDED、FAILED',
    system_refund_no VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NULL COMMENT '系统退款的资金流水号',
    system_refund_version BIGINT NOT NULL DEFAULT 0 COMMENT '系统退款执行版本',
    system_refund_reason VARCHAR(64) NULL COMMENT '系统退款原因',
    address_id BIGINT NOT NULL COMMENT '收货地址ID',
    user_coupon_id BIGINT NULL COMMENT '使用的用户券ID',
    status VARCHAR(32) NOT NULL COMMENT '订单状态：CREATING、CREATE_FAILED、CREATED、WAIT_GROUP、WAIT_SHIP、SHIPPED、ARRIVED、RECEIVED、CANCELLED、CLOSED',
    create_time BIGINT NOT NULL COMMENT '创建时间（Unix秒）',
    update_time BIGINT NOT NULL COMMENT '最后更新时间（Unix秒）',
    PRIMARY KEY (id),
    UNIQUE KEY uk_order_no (order_no),
    UNIQUE KEY uk_order_request_id (request_id),
    KEY idx_order_user_time (user_id, create_time),
    KEY idx_order_activity (activity_id),
    KEY idx_order_team (team_id),
    KEY idx_order_expired (status, id, payment_deadline_at),
    KEY idx_order_status_time (status, create_time),
    KEY idx_order_system_refund (system_refund_status, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='订单主表';

CREATE TABLE IF NOT EXISTS t_order_item (
    order_id BIGINT NOT NULL COMMENT '所属订单ID',
    sku_id BIGINT NOT NULL COMMENT '商品SKU ID',
    quantity INT NOT NULL COMMENT '购买数量',
    original_unit_price BIGINT NOT NULL COMMENT '优惠前单价（分）',
    deal_unit_price BIGINT NOT NULL COMMENT '实际成交单价（分）',
    original_subtotal BIGINT NOT NULL COMMENT '优惠前小计（分）',
    activity_discount_subtotal BIGINT NOT NULL DEFAULT 0 COMMENT '活动优惠小计（分）',
    deal_subtotal BIGINT NOT NULL COMMENT '实际成交小计（分）',
    create_time BIGINT NOT NULL COMMENT '创建时间（Unix秒）',
    update_time BIGINT NOT NULL COMMENT '最后更新时间（Unix秒）',
    PRIMARY KEY (order_id, sku_id),
    KEY idx_order_item_sku (sku_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='订单商品项表';

CREATE TABLE IF NOT EXISTS t_order_create_process (
    request_id VARCHAR(128) NOT NULL COMMENT '下单请求幂等ID',
    order_id BIGINT NOT NULL COMMENT 'Try前预分配的稳定订单ID',
    user_id BIGINT NOT NULL COMMENT '下单用户ID',
    order_type VARCHAR(32) NOT NULL COMMENT '订单类型：NORMAL、GROUP_BUY',
    user_coupon_id BIGINT NULL COMMENT '预留的用户券ID',
    group_action VARCHAR(32) NULL COMMENT '拼团动作：OPEN_TEAM、JOIN_TEAM',
    target_team_id BIGINT NULL COMMENT '参团时目标队伍ID',
    request_fingerprint VARCHAR(255) NOT NULL COMMENT '请求业务参数指纹，用于识别幂等冲突',
    request_snapshot_json LONGTEXT NOT NULL COMMENT '下单请求快照JSON',
    price_snapshot_json LONGTEXT NOT NULL COMMENT '定价快照JSON',
    address_snapshot_json JSON NOT NULL COMMENT '创建流程冻结的收货地址',
    payable_amount BIGINT NOT NULL COMMENT '计算后的应付金额（分）',
    quote_expire_at BIGINT NOT NULL COMMENT '价格报价失效时间（Unix毫秒）',
    status VARCHAR(32) NOT NULL COMMENT '创建流程状态：TRYING、COMMITTED、ABORTED',
    owner_token VARCHAR(128) NOT NULL COMMENT '当前流程租约持有者令牌',
    lease_until BIGINT NOT NULL COMMENT '当前流程租约到期时间（Unix秒）',
    decision_deadline BIGINT NOT NULL COMMENT '订单创建最终决策截止时间（Unix秒）',
    last_progress_at BIGINT NOT NULL COMMENT '最后取得流程进展的时间（Unix秒）',
    failure_code VARCHAR(64) NULL COMMENT '业务失败码',
    failure_reason VARCHAR(1024) NULL COMMENT '业务失败原因',
    last_technical_error TEXT NULL COMMENT '最后一次技术异常信息',
    retry_count INT NOT NULL DEFAULT 0 COMMENT '技术重试次数',
    version BIGINT NOT NULL DEFAULT 0 COMMENT '乐观锁版本号',
    create_time BIGINT NOT NULL COMMENT '创建时间（Unix秒）',
    update_time BIGINT NOT NULL COMMENT '最后更新时间（Unix秒）',
    PRIMARY KEY (order_id),
    UNIQUE KEY uk_order_process_request (request_id),
    KEY idx_order_process_recovery (status, lease_until, decision_deadline, last_progress_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='订单创建可靠性流程表';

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
    deliver_at BIGINT NULL COMMENT '计划投递时间（源码传入的时间戳）',
    status VARCHAR(32) NOT NULL COMMENT '投递状态：PENDING、SENT',
    retry_count INT NOT NULL DEFAULT 0 COMMENT '已重试次数',
    next_retry_time BIGINT NULL COMMENT '下次重试时间（源码传入的时间戳）',
    last_error TEXT NULL COMMENT '最后一次投递错误',
    create_time BIGINT NOT NULL COMMENT '创建时间（Unix秒）',
    update_time BIGINT NOT NULL COMMENT '最后更新时间（Unix秒）',
    sent_time BIGINT NULL COMMENT '发送成功时间（Unix秒）',
    PRIMARY KEY (message_id),
    UNIQUE KEY uk_order_outbox_dedup (message_type, dedup_key),
    KEY idx_order_outbox_pending (status, next_retry_time, create_time),
    KEY idx_order_outbox_deliver (deliver_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Order可靠消息出站表';
