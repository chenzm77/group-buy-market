package com.github.chenzm77.order.types.enums;

import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public enum ResponseCode {

    SUCCESS("0000", "成功"),
    SYSTEM_ERROR("0001", "系统异常"),
    INVALID_PARAMETER("0002", "参数非法"),

    ORDER_NOT_FOUND("1001", "订单不存在"),
    ORDER_STATUS_INVALID("1002", "订单状态不允许此操作"),

    PRODUCT_NOT_FOUND("2001", "商品不存在"),
    SKU_NOT_FOUND("2002", "SKU不存在"),

    STOCK_INSUFFICIENT("3001", "库存不足"),
    QUOTA_INSUFFICIENT("3002", "活动限额不足"),

    TEAM_FULL("4001", "团已满"),
    ACTIVITY_INVALID("4002", "活动无效"),

    REQUEST_DUPLICATE("5001", "重复请求");

    private final String code;
    private final String info;
}
