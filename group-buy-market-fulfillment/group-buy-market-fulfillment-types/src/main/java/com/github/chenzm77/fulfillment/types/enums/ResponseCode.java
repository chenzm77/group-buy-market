package com.github.chenzm77.fulfillment.types.enums;

import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public enum ResponseCode {
    SUCCESS("0000", "成功"),
    SYSTEM_ERROR("0001", "系统异常"),
    INVALID_PARAMETER("0002", "参数非法"),
    FULFILLMENT_NOT_FOUND("4001", "履约单不存在"),
    FULFILLMENT_STATUS_INVALID("4002", "履约状态不合法");

    private final String code;
    private final String info;
}
