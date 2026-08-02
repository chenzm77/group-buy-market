package com.github.chenzm77.payment.types.enums;

import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public enum ResponseCode {
    SUCCESS("0000", "成功"),
    SYSTEM_ERROR("0001", "系统异常"),
    INVALID_PARAMETER("0002", "参数非法"),
    PAYMENT_NOT_FOUND("4001", "支付流水不存在"),
    PAYMENT_STATUS_INVALID("4002", "支付状态非法"),
    ORDER_STATUS_INVALID("4003", "订单状态非法"),
    ALIPAY_VERIFY_FAILED("4004", "支付宝回调验签失败"),
    AMOUNT_NOT_MATCH("4005", "支付金额不匹配"),
    CHANNEL_CALL_FAILED("4006", "支付渠道调用失败"),

    SYSTEM_INTERNAL_ERROR("500", "系统内部异常"),
    DB_QUERY_TIMEOUT("501", "数据库查询超时"),
    RPC_TIMEOUT("502", "依赖服务响应超时"),
    DB_CONNECTION_BUSY("503", "数据库连接繁忙"),
    DUPLICATE_KEY("409", "数据已存在");

    private final String code;
    private final String info;
}
