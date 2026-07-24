package com.github.chenzm77.refund.types.enums;

import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public enum ResponseCode {
    SUCCESS("0000", "成功"),
    SYSTEM_ERROR("0001", "系统异常"),
    INVALID_PARAMETER("0002", "参数非法"),
    REFUND_NOT_FOUND("5001", "退单不存在"),
    REFUND_STATUS_INVALID("5002", "退单状态不合法");

    private final String code;
    private final String info;
}
