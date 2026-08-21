package com.github.chenzm77.inventory.types.enums;

import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public enum ResponseCode {
    SUCCESS("0000", "成功"),
    SYSTEM_ERROR("0001", "系统异常"),
    INVALID_PARAMETER("0002", "参数非法"),
    STOCK_NOT_FOUND("1001", "库存不存在"),
    STOCK_INSUFFICIENT("1002", "库存不足"),
    QUOTA_NOT_FOUND("2001", "活动限额不存在"),
    QUOTA_INSUFFICIENT("2002", "活动限额不足"),
    BIZ_KEY_DUPLICATE("4001", "业务键重复"),

    ORDER_INVENTORY_NOT_FOUND("1101", "订单库存记录不存在"),
    ORDER_INVENTORY_STATUS_INVALID("1102", "订单库存状态非法"),
    INVENTORY_RESERVATION_CONFLICT("1106", "订单库存预留冲突（同一 orderId 不同 fingerprint）"),
    ORDER_CREATION_PROTOCOL_CONFLICT("1107", "创建决策协议冲突（订单已确认/售出/退款，不能按创建失败处理）"),

    SYSTEM_INTERNAL_ERROR("500", "系统内部异常"),
    DB_QUERY_TIMEOUT("501", "数据库查询超时"),
    RPC_TIMEOUT("502", "依赖服务响应超时"),
    DB_CONNECTION_BUSY("503", "数据库连接繁忙"),
    DUPLICATE_KEY("409", "数据已存在");

    private final String code;
    private final String info;
}
