-- 本文件严格根据 Fulfillment 服务 src/main 下的 Java 与 MyBatis Mapper 生成。

CREATE TABLE IF NOT EXISTS t_fulfillment_order (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '履约单主键',
    order_id BIGINT NOT NULL COMMENT '关联订单ID，一笔订单对应一张履约单',
    user_id BIGINT NOT NULL COMMENT '收货用户ID',
    address_snapshot LONGTEXT NOT NULL COMMENT '下单时收货地址快照JSON',
    status VARCHAR(32) NOT NULL COMMENT '履约状态：WAIT_SHIP、SHIPPED、ARRIVED、RECEIVED、CANCELED、REFUNDED',
    logistics_company VARCHAR(128) NULL COMMENT '物流公司',
    logistics_no VARCHAR(128) NULL COMMENT '物流单号',
    ship_time BIGINT NULL COMMENT '发货时间（Unix秒）',
    receive_time BIGINT NULL COMMENT '确认收货时间（Unix秒）',
    create_time BIGINT NOT NULL COMMENT '创建时间（Unix秒）',
    update_time BIGINT NOT NULL COMMENT '最后更新时间（Unix秒）',
    PRIMARY KEY (id),
    UNIQUE KEY uk_fulfillment_order_id (order_id),
    KEY idx_fulfillment_user (user_id),
    KEY idx_fulfillment_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='订单履约单表';
