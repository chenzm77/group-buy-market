package com.github.chenzm77.payment.types.enums;

import com.github.chenzm77.common.enums.ErrorCategory;

import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public enum ResponseCode {
    SUCCESS("0000", "成功", ErrorCategory.SUCCESS),
    SYSTEM_ERROR("0001", "系统异常", ErrorCategory.INTERNAL),
    INVALID_PARAMETER("0002", "参数非法", ErrorCategory.INVALID_ARGUMENT),
    PAYMENT_NOT_FOUND("4001", "支付流水不存在", ErrorCategory.NOT_FOUND),
    PAYMENT_STATUS_INVALID("4002", "支付状态非法", ErrorCategory.CONFLICT),
    ORDER_STATUS_INVALID("4003", "订单状态非法", ErrorCategory.CONFLICT),
    ALIPAY_VERIFY_FAILED("4004", "支付宝回调验签失败", ErrorCategory.FORBIDDEN),
    AMOUNT_NOT_MATCH("4005", "支付金额不匹配", ErrorCategory.CONFLICT),
    PAYMENT_ACCESS_DENIED("4007", "无权访问该支付单", ErrorCategory.FORBIDDEN),
    CHANNEL_CALL_FAILED("4006", "支付渠道调用失败", ErrorCategory.UNAVAILABLE),

    SYSTEM_INTERNAL_ERROR("500", "系统内部异常", ErrorCategory.INTERNAL),
    DB_QUERY_TIMEOUT("501", "数据库查询超时", ErrorCategory.UNAVAILABLE),
    RPC_TIMEOUT("502", "依赖服务响应超时", ErrorCategory.UNAVAILABLE),
    RPC_UNAVAILABLE("504", "依赖服务暂时不可用", ErrorCategory.UNAVAILABLE),
    DB_CONNECTION_BUSY("503", "数据库连接繁忙", ErrorCategory.UNAVAILABLE),
    DUPLICATE_KEY("409", "数据已存在", ErrorCategory.CONFLICT);

    private final String code;
    private final String info;
    private final ErrorCategory category;
}
