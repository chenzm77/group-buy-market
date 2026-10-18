-- 本文件严格根据 GroupBuy 服务 src/main 下的 Java 与 MyBatis Mapper 生成。

CREATE TABLE IF NOT EXISTS t_group_team (
    id BIGINT NOT NULL COMMENT '拼团队伍主键，由号段生成器分配',
    activity_id BIGINT NOT NULL COMMENT '拼团活动ID',
    spu_id BIGINT NOT NULL COMMENT '商品SPU ID',
    sku_id BIGINT NULL COMMENT '旧版单SKU镜像；订单创建Try阶段可为空',
    leader_user_id BIGINT NOT NULL COMMENT '团长用户ID',
    target_count INT NOT NULL COMMENT '成团目标人数',
    locked_count INT NOT NULL DEFAULT 0 COMMENT '已占用团位数量',
    paid_count INT NOT NULL DEFAULT 0 COMMENT '已支付成员数量',
    refund_count INT NOT NULL DEFAULT 0 COMMENT '成团后退款成员数量',
    has_refund_after_success TINYINT NOT NULL DEFAULT 0 COMMENT '成团后是否发生退款：0否、1是',
    status VARCHAR(32) NOT NULL COMMENT '队伍状态：WAIT_LEADER_ORDER、FORMING、SUCCESS、FAILED_TIMEOUT、CANCELED',
    expire_time BIGINT NULL COMMENT '队伍过期时间（Unix秒）；临时团确认前为空',
    version BIGINT NOT NULL DEFAULT 0 COMMENT '乐观锁版本号',
    create_time BIGINT NOT NULL COMMENT '创建时间（Unix秒）',
    update_time BIGINT NOT NULL COMMENT '最后更新时间（Unix秒）',
    PRIMARY KEY (id),
    KEY idx_group_team_activity (activity_id),
    KEY idx_group_team_sku (sku_id),
    KEY idx_group_team_leader (leader_user_id),
    KEY idx_group_team_timeout (status, expire_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='拼团队伍表';

CREATE TABLE IF NOT EXISTS t_group_team_member (
    id BIGINT NOT NULL COMMENT '拼团成员主键，由号段生成器分配',
    team_id BIGINT NOT NULL COMMENT '所属队伍ID',
    activity_id BIGINT NOT NULL COMMENT '拼团活动ID',
    user_id BIGINT NOT NULL COMMENT '参团用户ID',
    order_id BIGINT NULL COMMENT '绑定订单ID，创建订单前可为空',
    request_id VARCHAR(128) NOT NULL COMMENT '参团请求幂等ID',
    role VARCHAR(32) NOT NULL COMMENT '成员角色：LEADER、MEMBER',
    status VARCHAR(32) NOT NULL COMMENT '成员状态：PENDING_ORDER、WAIT_PAY、GROUPING、GROUP_SUCCESS、CANCELED、REFUNDED',
    version BIGINT NOT NULL DEFAULT 0 COMMENT '乐观锁版本号',
    create_time BIGINT NOT NULL COMMENT '创建时间（Unix秒）',
    update_time BIGINT NOT NULL COMMENT '最后更新时间（Unix秒）',
    PRIMARY KEY (id),
    UNIQUE KEY uk_group_member_request (request_id),
    UNIQUE KEY uk_group_member_order (order_id),
    KEY idx_group_member_team_status (team_id, status),
    KEY idx_group_member_user (user_id),
    KEY idx_group_member_timeout (status, create_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='拼团队伍成员表';

CREATE TABLE IF NOT EXISTS t_group_order_reservation (
    order_id BIGINT NOT NULL COMMENT '订单ID，一笔订单对应一条拼团预留',
    spu_id BIGINT NULL COMMENT '商品SPU ID；取消墓碑可为空',
    activity_id BIGINT NULL COMMENT '拼团活动ID；取消墓碑可为空',
    user_id BIGINT NULL COMMENT '下单用户ID；取消墓碑可为空',
    group_action VARCHAR(32) NULL COMMENT '拼团动作：OPEN_TEAM、JOIN_TEAM；取消墓碑可为空',
    target_team_id BIGINT NULL COMMENT '参团时目标队伍ID',
    target_count INT NULL COMMENT '开团时目标成团人数',
    expire_seconds BIGINT NULL COMMENT '开团有效时长（秒）',
    team_id BIGINT NULL COMMENT '实际占用或创建的队伍ID',
    team_member_id BIGINT NULL COMMENT '实际创建的队伍成员ID',
    resource_fingerprint VARCHAR(255) NULL COMMENT '预留资源参数指纹；取消墓碑可为空',
    status VARCHAR(32) NOT NULL COMMENT '预留状态：TRIED、CONFIRMED、CANCELLED',
    cancel_reason VARCHAR(1024) NULL COMMENT '取消原因',
    version BIGINT NOT NULL DEFAULT 0 COMMENT '乐观锁版本号',
    create_time BIGINT NOT NULL COMMENT '创建时间（Unix秒）',
    update_time BIGINT NOT NULL COMMENT '最后更新时间（Unix秒）',
    PRIMARY KEY (order_id),
    KEY idx_group_reservation_reconcile (status, create_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='订单拼团资源预留表';

CREATE TABLE IF NOT EXISTS group_buy_activity_stats (
    activity_id BIGINT NOT NULL COMMENT '拼团活动ID',
    spu_id BIGINT NOT NULL COMMENT '商品SPU ID',
    success_team_count INT NOT NULL DEFAULT 0 COMMENT '成功成团队伍数量',
    active_team_count INT NOT NULL DEFAULT 0 COMMENT '当前进行中队伍数量',
    success_member_count INT NOT NULL DEFAULT 0 COMMENT '成功成团成员累计数量',
    joined_member_count INT NOT NULL DEFAULT 0 COMMENT '加入拼团成员累计数量',
    version BIGINT NOT NULL DEFAULT 0 COMMENT '统计投影版本号',
    create_time BIGINT NOT NULL DEFAULT (UNIX_TIMESTAMP()) COMMENT '创建时间（Unix秒）',
    update_time BIGINT NOT NULL DEFAULT (UNIX_TIMESTAMP()) COMMENT '最后更新时间（Unix秒）',
    PRIMARY KEY (activity_id),
    KEY idx_activity_stats_spu (spu_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='拼团活动统计投影表';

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
    UNIQUE KEY uk_groupbuy_outbox_dedup (message_type, dedup_key),
    KEY idx_groupbuy_outbox_pending (status, next_retry_time, create_time),
    KEY idx_groupbuy_outbox_deliver (deliver_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='GroupBuy可靠消息出站表';

CREATE TABLE IF NOT EXISTS t_id_segment (
    biz_tag VARCHAR(64) CHARACTER SET ascii NOT NULL COMMENT 'ID业务标识',
    max_id BIGINT NOT NULL DEFAULT 0 COMMENT '已经分配的最大号段边界',
    step INT NOT NULL DEFAULT 1000 COMMENT '每次申请的号段长度',
    update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '最后分配时间',
    PRIMARY KEY (biz_tag)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='GroupBuy服务ID号段表';

INSERT IGNORE INTO t_id_segment (biz_tag, max_id, step) VALUES
('group_team', 0, 1000),
('group_team_member', 0, 1000);
