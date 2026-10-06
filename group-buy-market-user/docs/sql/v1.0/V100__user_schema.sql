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
