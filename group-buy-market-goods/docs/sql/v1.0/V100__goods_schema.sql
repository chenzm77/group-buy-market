-- 本文件严格根据 Goods 服务 src/main 下的 Java 与 MyBatis Mapper 生成。
-- 字符串长度为与当前源码用途匹配的保守容量；不引入源码未表达的外键约束。

-- 保留删除后的版本。同一 SPU 的商品、规格、SKU 和活动变更共用一个序列。
CREATE TABLE IF NOT EXISTS spu_index_revision (
    spu_id BIGINT NOT NULL,
    product_version BIGINT NOT NULL,
    PRIMARY KEY (spu_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='搜索商品快照版本，不含销量';

CREATE TABLE IF NOT EXISTS spu (
    id BIGINT NOT NULL COMMENT 'SPU主键，由号段生成器分配',
    name VARCHAR(255) NOT NULL COMMENT '商品名称',
    main_image VARCHAR(1024) NULL COMMENT '商品主图公共访问URL',
    carousel_images JSON NOT NULL COMMENT '商品轮播图URL数组JSON',
    detail_images JSON NOT NULL COMMENT '商品详情长图URL数组JSON',
    tags JSON NOT NULL COMMENT '商品标签数组JSON',
    status TINYINT NOT NULL DEFAULT 0 COMMENT '商品状态：0草稿、1已发布、2已下架',
    create_time BIGINT NOT NULL COMMENT '创建时间（Unix秒）',
    update_time BIGINT NOT NULL COMMENT '最后更新时间（Unix秒）',
    PRIMARY KEY (id),
    KEY idx_spu_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='SPU商品主表';

CREATE TABLE IF NOT EXISTS sku (
    id BIGINT NOT NULL COMMENT 'SKU主键，由号段生成器分配',
    spu_id BIGINT NOT NULL COMMENT '所属SPU ID',
    spec_json JSON NOT NULL COMMENT 'SKU规格组合快照JSON',
    spec_signature VARCHAR(512) CHARACTER SET ascii NOT NULL COMMENT '规范化规格组合签名',
    price BIGINT NOT NULL COMMENT 'SKU价格（分）',
    image VARCHAR(1024) NULL COMMENT 'SKU图片公共访问URL',
    status TINYINT NOT NULL DEFAULT 1 COMMENT 'SKU状态：0禁用、1启用',
    create_time BIGINT NOT NULL COMMENT '创建时间（Unix秒）',
    update_time BIGINT NOT NULL COMMENT '最后更新时间（Unix秒）',
    PRIMARY KEY (id),
    KEY idx_sku_spu_id (spu_id),
    UNIQUE KEY uk_sku_spu_spec (spu_id, spec_signature)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='SKU商品规格表';

CREATE TABLE IF NOT EXISTS spu_spec_key (
    id BIGINT NOT NULL COMMENT '规格维度主键，由号段生成器分配',
    spu_id BIGINT NOT NULL COMMENT '所属SPU ID',
    spec_name VARCHAR(128) NOT NULL COMMENT '规格维度名称，如颜色、尺码',
    image_enabled TINYINT NOT NULL DEFAULT 0 COMMENT '该规格维度是否支持图片：0否、1是',
    sort_order INT NOT NULL DEFAULT 0 COMMENT '展示排序值，数值越小越靠前',
    create_time BIGINT NOT NULL COMMENT '创建时间（Unix秒）',
    update_time BIGINT NOT NULL COMMENT '最后更新时间（Unix秒）',
    PRIMARY KEY (id),
    KEY idx_spec_key_spu_sort (spu_id, sort_order, id),
    UNIQUE KEY uk_spec_key_spu_name (spu_id, spec_name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='SPU规格维度表';

CREATE TABLE IF NOT EXISTS spu_spec_value (
    id BIGINT NOT NULL COMMENT '规格值主键，由号段生成器分配',
    spu_id BIGINT NOT NULL COMMENT '所属SPU ID',
    spec_key_id BIGINT NOT NULL COMMENT '所属规格维度ID',
    spec_value VARCHAR(128) NOT NULL COMMENT '规格值，如红色、M码',
    image VARCHAR(1024) NULL COMMENT '规格值图片公共访问URL',
    sort_order INT NOT NULL DEFAULT 0 COMMENT '展示排序值，数值越小越靠前',
    create_time BIGINT NOT NULL COMMENT '创建时间（Unix秒）',
    update_time BIGINT NOT NULL COMMENT '最后更新时间（Unix秒）',
    PRIMARY KEY (id),
    KEY idx_spec_value_spu_sort (spu_id, sort_order, id),
    KEY idx_spec_value_key_sort (spec_key_id, sort_order, id),
    UNIQUE KEY uk_spec_value_key_name (spec_key_id, spec_value)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='SPU规格值表';

CREATE TABLE IF NOT EXISTS activity (
    id BIGINT NOT NULL COMMENT '活动主键，由号段生成器分配',
    spu_id BIGINT NOT NULL COMMENT '活动关联SPU ID',
    name VARCHAR(255) NOT NULL COMMENT '活动名称',
    start_time BIGINT NOT NULL COMMENT '活动开始时间（Unix秒）',
    end_time BIGINT NOT NULL COMMENT '活动结束时间（Unix秒）',
    group_size INT NOT NULL COMMENT '拼团成团人数',
    status TINYINT NOT NULL DEFAULT 0 COMMENT '活动状态：0禁用、1启用、2初始化额度中',
    creation_request_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NULL COMMENT '创建请求幂等标识',
    creation_fingerprint CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NULL COMMENT '创建请求内容摘要',
    create_time BIGINT NOT NULL COMMENT '创建时间（Unix秒）',
    PRIMARY KEY (id),
    UNIQUE KEY uk_activity_creation_request (creation_request_id),
    KEY idx_activity_spu_effective (spu_id, status, start_time, end_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='商品拼团活动配置表';

CREATE TABLE IF NOT EXISTS activity_item (
    activity_id BIGINT NOT NULL COMMENT '所属活动ID',
    sku_id BIGINT NOT NULL COMMENT '活动关联SKU ID',
    seckill_price BIGINT NOT NULL COMMENT '活动成交单价（分）',
    create_time BIGINT NOT NULL COMMENT '创建时间（Unix秒）',
    PRIMARY KEY (activity_id, sku_id),
    KEY idx_activity_item_sku (sku_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='活动SKU配置表';

CREATE TABLE IF NOT EXISTS product_sales_stats (
    spu_id BIGINT NOT NULL COMMENT 'SPU ID，同时作为统计记录主键',
    effective_sale_quantity BIGINT NOT NULL DEFAULT 0 COMMENT '订单首次进入待发货时累计的售出件数',
    version BIGINT NOT NULL DEFAULT 1 COMMENT '销量投影版本号',
    update_time BIGINT NOT NULL COMMENT '最后更新时间（Unix秒）',
    PRIMARY KEY (spu_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='商品销量投影统计表';

CREATE TABLE IF NOT EXISTS product_sales_event_log (
    event_id VARCHAR(128) NOT NULL COMMENT '销量事件唯一ID，用于消费去重',
    message_type VARCHAR(64) NOT NULL COMMENT '消息类型',
    order_id BIGINT NOT NULL COMMENT '关联订单ID',
    spu_id BIGINT NOT NULL COMMENT '关联SPU ID',
    create_time BIGINT NOT NULL COMMENT '事件处理时间（Unix秒）',
    PRIMARY KEY (event_id),
    UNIQUE KEY uk_sales_order_type (order_id, message_type),
    KEY idx_sales_event_order (order_id),
    KEY idx_sales_event_spu (spu_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='商品销量事件消费去重表';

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
    UNIQUE KEY uk_goods_outbox_dedup (message_type, dedup_key),
    KEY idx_goods_outbox_pending (status, next_retry_time, create_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Goods可靠消息出站表';

CREATE TABLE IF NOT EXISTS t_id_segment (
    biz_tag VARCHAR(64) NOT NULL COMMENT 'ID业务标识',
    max_id BIGINT NOT NULL DEFAULT 0 COMMENT '已经分配的最大号段边界',
    step INT NOT NULL DEFAULT 1000 COMMENT '每次申请的号段长度',
    update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '最后分配时间',
    PRIMARY KEY (biz_tag)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Goods服务ID号段表';

INSERT IGNORE INTO t_id_segment (biz_tag, max_id, step) VALUES
('spu', 0, 1000),
('sku', 0, 1000),
('spu_spec_key', 0, 1000),
('spu_spec_value', 0, 1000),
('activity', 0, 1000);
