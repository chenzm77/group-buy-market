-- 本文件严格根据 Inventory 服务 src/main 下的 Java 与 MyBatis Mapper 生成。
-- 已知源码缺口：StockMapper.selectBySkuIds 当前误查 t_stock；其余库存操作均使用 t_sku_stock。
-- 本DDL只创建真实库存主表 t_sku_stock，不为错误查询虚构 t_stock 表。

CREATE TABLE IF NOT EXISTS t_sku_stock (
    id BIGINT NOT NULL COMMENT '库存记录主键，由应用侧赋值',
    sku_id BIGINT NOT NULL COMMENT 'SKU ID，每个SKU一条库存记录',
    total_stock INT NOT NULL COMMENT '总库存数量',
    available_stock INT NOT NULL COMMENT '当前可用库存数量',
    locked_stock INT NOT NULL DEFAULT 0 COMMENT '订单预留锁定库存数量',
    sold_stock INT NOT NULL DEFAULT 0 COMMENT '已确认售出库存数量',
    create_time BIGINT NOT NULL COMMENT '创建时间（Unix秒）',
    update_time BIGINT NOT NULL COMMENT '最后更新时间（Unix秒）',
    PRIMARY KEY (id),
    UNIQUE KEY uk_stock_sku (sku_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='SKU库存资源表';

CREATE TABLE IF NOT EXISTS t_activity_quota (
    id BIGINT NOT NULL COMMENT '活动配额记录主键，由应用侧赋值',
    activity_id BIGINT NOT NULL COMMENT '活动ID',
    sku_id BIGINT NOT NULL COMMENT 'SKU ID',
    total_quota INT NOT NULL COMMENT '活动总配额',
    available_quota INT NOT NULL COMMENT '当前可用活动配额',
    locked_quota INT NOT NULL DEFAULT 0 COMMENT '订单预留锁定配额',
    used_quota INT NOT NULL DEFAULT 0 COMMENT '已确认使用配额',
    create_time BIGINT NOT NULL COMMENT '创建时间（Unix秒）',
    update_time BIGINT NOT NULL COMMENT '最后更新时间（Unix秒）',
    PRIMARY KEY (id),
    UNIQUE KEY uk_quota_activity_sku (activity_id, sku_id),
    KEY idx_quota_sku (sku_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='活动SKU限额资源表';

CREATE TABLE IF NOT EXISTS t_order_inventory (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '订单库存预留主键',
    request_id VARCHAR(128) NULL COMMENT '旧版订单创建请求ID，新流程不依赖',
    order_id BIGINT NOT NULL COMMENT '订单ID，一笔订单对应一条库存预留',
    spu_id BIGINT NULL COMMENT '商品SPU ID；取消墓碑可为空',
    sku_id BIGINT NULL COMMENT '旧版单SKU镜像；多SKU预留及取消墓碑可为空',
    activity_id BIGINT NULL COMMENT '活动ID，普通订单可为空',
    quantity INT NULL COMMENT '旧版单SKU数量镜像；多SKU预留及取消墓碑可为空',
    resource_fingerprint VARCHAR(255) NULL COMMENT '预留资源参数指纹；取消墓碑可为空',
    status VARCHAR(32) NOT NULL COMMENT '预留状态：RESERVED、ORDER_CONFIRMED、SOLD、RELEASED、REFUNDED、CREATION_CANCELLED',
    cancel_reason VARCHAR(1024) NULL COMMENT '取消或释放原因',
    refund_id VARCHAR(128) NULL COMMENT '退款操作ID，用于退款幂等',
    version BIGINT NOT NULL DEFAULT 0 COMMENT '乐观锁版本号',
    create_time BIGINT NOT NULL COMMENT '创建时间（Unix秒）',
    update_time BIGINT NOT NULL COMMENT '最后更新时间（Unix秒）',
    PRIMARY KEY (id),
    UNIQUE KEY uk_order_inventory_order (order_id),
    KEY idx_order_inventory_request (request_id),
    KEY idx_order_inventory_reconcile (status, create_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='订单库存预留状态表';

CREATE TABLE IF NOT EXISTS t_order_inventory_item (
    id BIGINT NOT NULL AUTO_INCREMENT COMMENT '订单库存预留明细主键',
    order_inventory_id BIGINT NOT NULL COMMENT '所属订单库存预留ID',
    sku_id BIGINT NOT NULL COMMENT '预留SKU ID',
    quantity INT NOT NULL COMMENT '预留数量',
    create_time BIGINT NOT NULL COMMENT '创建时间（Unix秒）',
    update_time BIGINT NOT NULL COMMENT '最后更新时间（Unix秒）',
    PRIMARY KEY (id),
    UNIQUE KEY uk_order_inventory_item_sku (order_inventory_id, sku_id),
    KEY idx_inventory_item_sku (sku_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='订单库存预留明细表';
