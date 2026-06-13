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
    DEDUCTION_PROCESSING("3001", "前一请求处理中"),
    DEDUCTION_ALREADY_SUCCESS("3002", "已扣减成功"),
    DEDUCTION_FAILED("3003", "扣减已失败"),
    BIZ_KEY_DUPLICATE("4001", "业务键重复");

    private final String code;
    private final String info;
}
