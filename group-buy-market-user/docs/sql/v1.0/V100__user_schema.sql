-- 本文件严格根据 User 服务 src/main 下的 Java 与 MyBatis Mapper 生成。
-- 字符串长度为与当前源码用途匹配的保守容量；不引入跨服务外键。

CREATE TABLE IF NOT EXISTS t_user (
    id BIGINT NOT NULL COMMENT '用户主键，由应用侧ID生成器赋值',
    public_user_id CHAR(32) CHARACTER SET ascii NOT NULL COMMENT '对外公开的不可预测用户标识（UUID无连字符）',
    phone VARCHAR(32) NOT NULL COMMENT '用户手机号，登录与查询唯一标识',
    nickname VARCHAR(128) NOT NULL COMMENT '用户昵称',
    avatar VARCHAR(1024) NULL COMMENT '用户头像公共访问URL',
    role VARCHAR(32) NOT NULL DEFAULT 'USER' COMMENT '用户角色：USER、ADMIN',
    status TINYINT NOT NULL DEFAULT 1 COMMENT '用户状态：0禁用、1正常',
    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '最后更新时间',
    PRIMARY KEY (id),
    UNIQUE KEY uk_user_public_id (public_user_id),
    UNIQUE KEY uk_user_phone (phone)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='用户基础资料表';

CREATE TABLE IF NOT EXISTS t_address (
    id BIGINT NOT NULL COMMENT '收货地址主键，由应用侧ID生成器赋值',
    user_id BIGINT NOT NULL COMMENT '地址所属用户ID',
    receiver_name VARCHAR(128) NOT NULL COMMENT '收货人姓名',
    receiver_phone VARCHAR(32) NOT NULL COMMENT '收货人手机号',
    province VARCHAR(64) NOT NULL COMMENT '省级行政区',
    city VARCHAR(64) NOT NULL COMMENT '市级行政区',
    district VARCHAR(64) NOT NULL COMMENT '区县级行政区',
    detail_address VARCHAR(512) NOT NULL COMMENT '详细收货地址',
    is_default TINYINT NOT NULL DEFAULT 0 COMMENT '是否默认地址：0否、1是',
    create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
    update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '最后更新时间',
    PRIMARY KEY (id),
    KEY idx_address_user_order (user_id, is_default, create_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='用户收货地址表';

CREATE TABLE IF NOT EXISTS t_id_segment (
    biz_tag VARCHAR(64) NOT NULL COMMENT 'ID业务标识',
    max_id BIGINT NOT NULL DEFAULT 0 COMMENT '已经分配的最大号段边界',
    step INT NOT NULL DEFAULT 1000 COMMENT '每次申请的号段长度',
    update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '最后分配时间',
    PRIMARY KEY (biz_tag)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='User服务ID号段表';

INSERT IGNORE INTO t_id_segment (biz_tag, max_id, step)
SELECT 'user', COALESCE(MAX(id), 0), 1000 FROM t_user;

INSERT IGNORE INTO t_id_segment (biz_tag, max_id, step)
SELECT 'address', COALESCE(MAX(id), 0), 1000 FROM t_address;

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
    UNIQUE KEY uk_user_outbox_dedup (message_type, dedup_key),
    KEY idx_user_outbox_pending (status, next_retry_time, create_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='User可靠消息出站表';
