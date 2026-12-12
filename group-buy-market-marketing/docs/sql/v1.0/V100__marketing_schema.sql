-- 本文件严格根据 Marketing 服务 src/main 下的 Java 与 MyBatis Mapper 生成。
-- 不引入跨服务外键，金额单位均为分，时间字段按源码保存为Unix时间戳。

CREATE TABLE IF NOT EXISTS coupon_template (
    template_id BIGINT NOT NULL COMMENT '优惠券模板主键（号段模式）',
    spu_id BIGINT NOT NULL COMMENT '适用商品SPU ID',
    discount_amount BIGINT NOT NULL COMMENT '优惠金额（分）',
    effective_type VARCHAR(32) NOT NULL COMMENT '有效期类型：FIXED_RANGE、AFTER_RECEIVE',
    valid_from BIGINT NULL COMMENT '固定有效期开始时间（Unix秒）',
    valid_until BIGINT NULL COMMENT '固定有效期结束时间（Unix秒）',
    valid_duration_seconds BIGINT NULL COMMENT '领取后有效时长（秒）',
    issue_total BIGINT NOT NULL COMMENT '计划发放总量',
    issued_count BIGINT NOT NULL DEFAULT 0 COMMENT '已发放数量',
    per_user_limit BIGINT NOT NULL COMMENT '每个用户限领数量',
    status VARCHAR(32) NOT NULL COMMENT '模板状态：DRAFT、ACTIVE、STOPPED、EXPIRED',
    version BIGINT NOT NULL DEFAULT 0 COMMENT '版本号',
    create_time BIGINT NOT NULL COMMENT '创建时间（Unix秒）',
    update_time BIGINT NOT NULL COMMENT '最后更新时间（Unix秒）',
    PRIMARY KEY (template_id),
    KEY idx_coupon_template_spu_status (spu_id, status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='优惠券模板表';

CREATE TABLE IF NOT EXISTS user_coupon (
    user_coupon_id BIGINT NOT NULL COMMENT '用户优惠券主键（号段模式）',
    template_id BIGINT NOT NULL COMMENT '优惠券模板ID',
    user_id BIGINT NOT NULL COMMENT '持券用户ID',
    spu_id BIGINT NOT NULL COMMENT '适用商品SPU ID',
    discount_amount_snapshot BIGINT NOT NULL COMMENT '领取时优惠金额快照（分）',
    status VARCHAR(32) NOT NULL COMMENT '用户券状态：AVAILABLE、RESERVING、LOCKED、USED、EXPIRED',
    received_at BIGINT NOT NULL COMMENT '领取时间（Unix时间戳）',
    valid_from BIGINT NOT NULL COMMENT '券有效期开始时间（Unix毫秒）',
    valid_until BIGINT NOT NULL COMMENT '券有效期结束时间（Unix毫秒，不含）',
    reservation_request_id VARCHAR(128) NULL COMMENT '订单创建预留请求ID',
    reservation_order_id BIGINT NULL COMMENT '预留绑定订单ID',
    reservation_expire_time BIGINT NULL COMMENT '预留过期时间（Unix时间戳）',
    lock_order_id BIGINT NULL COMMENT '锁定该券的订单ID',
    used_order_id BIGINT NULL COMMENT '实际核销该券的订单ID',
    restore_refund_no VARCHAR(128) NULL COMMENT '恢复优惠券的退款流水号',
    version BIGINT NOT NULL DEFAULT 0 COMMENT '乐观锁版本号',
    create_time BIGINT NOT NULL COMMENT '创建时间（Unix秒）',
    update_time BIGINT NOT NULL COMMENT '最后更新时间（Unix秒）',
    PRIMARY KEY (user_coupon_id),
    KEY idx_user_coupon_user_template (user_id, template_id),
    KEY idx_user_coupon_available (user_id, spu_id, status),
    KEY idx_user_coupon_reservation_request (reservation_request_id),
    KEY idx_user_coupon_reservation_order (reservation_order_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='用户优惠券实例表';

CREATE TABLE IF NOT EXISTS t_order_coupon (
    order_id BIGINT NOT NULL COMMENT '订单ID，一笔订单对应一条券分支',
    user_coupon_id BIGINT NULL COMMENT '使用的用户券ID；取消墓碑可为空',
    user_id BIGINT NULL COMMENT '下单用户ID；取消墓碑可为空',
    spu_id BIGINT NULL COMMENT '商品SPU ID；取消墓碑可为空',
    discount_amount_snapshot BIGINT NULL COMMENT '订单优惠金额快照（分）；取消墓碑可为空',
    resource_fingerprint VARCHAR(255) NULL COMMENT '优惠券资源参数指纹；取消墓碑可为空',
    status VARCHAR(32) NOT NULL COMMENT '订单券状态：RESERVED、ORDER_CONFIRMED、USED、RELEASED、RESTORED、CREATION_CANCELLED',
    cancel_reason VARCHAR(1024) NULL COMMENT '取消或释放原因',
    restore_refund_no VARCHAR(128) NULL COMMENT '恢复优惠券的退款流水号',
    version BIGINT NOT NULL DEFAULT 0 COMMENT '乐观锁版本号',
    create_time BIGINT NOT NULL COMMENT '创建时间（Unix秒）',
    update_time BIGINT NOT NULL COMMENT '最后更新时间（Unix秒）',
    PRIMARY KEY (order_id),
    KEY idx_order_coupon_reconcile (status, create_time),
    KEY idx_order_coupon_user_coupon (user_coupon_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='订单优惠券资源分支表';

CREATE TABLE IF NOT EXISTS lottery_activity (
    activity_id BIGINT NOT NULL COMMENT '抽奖活动主键（号段模式）',
    name VARCHAR(255) NOT NULL COMMENT '抽奖活动名称',
    start_time BIGINT NOT NULL COMMENT '活动开始时间（Unix秒）',
    end_time BIGINT NOT NULL COMMENT '活动结束时间（Unix秒）',
    status VARCHAR(32) NOT NULL COMMENT '活动状态：ACTIVE、STOPPED、EXPIRED',
    daily_draw_limit INT NOT NULL COMMENT '每个用户每日抽奖上限',
    total_draw_limit INT NOT NULL COMMENT '每个用户总抽奖上限',
    version BIGINT NOT NULL DEFAULT 0 COMMENT '版本号',
    create_time BIGINT NOT NULL COMMENT '创建时间（Unix秒）',
    update_time BIGINT NOT NULL COMMENT '最后更新时间（Unix秒）',
    PRIMARY KEY (activity_id),
    KEY idx_lottery_activity_status_time (status, start_time, end_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='抽奖活动表';

CREATE TABLE IF NOT EXISTS lottery_prize (
    prize_id BIGINT NOT NULL COMMENT '抽奖奖品主键（号段模式）',
    activity_id BIGINT NOT NULL COMMENT '所属抽奖活动ID',
    label VARCHAR(128) NOT NULL,
    display_order INT NOT NULL,
    prize_type VARCHAR(32) NOT NULL COMMENT '奖品类型：COUPON、NONE',
    prize_ref_id BIGINT NULL COMMENT '奖品关联资源ID，如优惠券模板ID',
    weight INT NOT NULL COMMENT '抽奖权重',
    total_stock BIGINT NOT NULL COMMENT '奖品总库存',
    available_stock BIGINT NOT NULL COMMENT '奖品可用库存',
    status VARCHAR(32) NOT NULL COMMENT '奖品状态',
    version BIGINT NOT NULL DEFAULT 0 COMMENT '版本号',
    PRIMARY KEY (prize_id),
    UNIQUE KEY uk_lottery_prize_position (activity_id, display_order)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='抽奖奖品配置表';

CREATE TABLE IF NOT EXISTS draw_record (
    draw_id BIGINT NOT NULL COMMENT '抽奖记录主键（号段模式）',
    request_id VARCHAR(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '抽奖请求幂等ID',
    activity_id BIGINT NOT NULL COMMENT '抽奖活动ID',
    user_id BIGINT NOT NULL COMMENT '抽奖用户ID',
    prize_id BIGINT NULL COMMENT '命中奖品ID',
    result VARCHAR(32) NOT NULL COMMENT '抽奖结果：HIT、NONE',
    random_value VARCHAR(255) NOT NULL COMMENT '本次抽奖随机值记录',
    user_coupon_id BIGINT NULL COMMENT '中奖后发放的用户券ID',
    create_time BIGINT NOT NULL COMMENT '创建时间（Unix秒）',
    PRIMARY KEY (draw_id),
    UNIQUE KEY uk_draw_request (activity_id, user_id, request_id),
    KEY idx_draw_activity_user (activity_id, user_id, create_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='用户抽奖记录表';

-- 唯一首页展示位。排期写入共用一行锁，版本差记录尚未送达 Redis 的失效操作。
CREATE TABLE IF NOT EXISTS lottery_homepage (
    slot_id INT NOT NULL PRIMARY KEY,
    revision BIGINT NOT NULL DEFAULT 0,
    invalidated_revision BIGINT NOT NULL DEFAULT 0
) ENGINE=InnoDB;
INSERT IGNORE INTO lottery_homepage (slot_id) VALUES (1);

CREATE TABLE IF NOT EXISTS lottery_draw_quota (
    activity_id BIGINT NOT NULL,
    user_id BIGINT NOT NULL,
    draw_day DATE NOT NULL,
    daily_used INT NOT NULL DEFAULT 0,
    total_used INT NOT NULL DEFAULT 0,
    PRIMARY KEY (activity_id, user_id)
) ENGINE=InnoDB;

CREATE TABLE IF NOT EXISTS t_id_segment (
    biz_tag VARCHAR(64) CHARACTER SET ascii NOT NULL COMMENT '号段业务标识',
    max_id BIGINT NOT NULL DEFAULT 0 COMMENT '已经分配出去的最大ID',
    step INT NOT NULL COMMENT '每次分配的号段长度',
    update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '最后分配时间',
    PRIMARY KEY (biz_tag)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='分布式ID号段分配表';

INSERT IGNORE INTO t_id_segment (biz_tag, max_id, step) VALUES
    ('coupon_template', 0, 1000),
    ('user_coupon', 0, 1000),
    ('lottery_activity', 0, 1000),
    ('lottery_prize', 0, 1000),
    ('draw_record', 0, 1000);
