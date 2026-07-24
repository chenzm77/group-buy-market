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
    CHANNEL_CALL_FAILED("4006", "支付渠道调用失败");

    private final String code;
    private final String info;
}
