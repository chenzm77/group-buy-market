package com.github.chenzm77.marketing.types.enums;

import com.github.chenzm77.common.enums.ErrorCategory;

import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public enum ResponseCode {
    SUCCESS("200", "成功", ErrorCategory.SUCCESS),
    INVALID_PARAMETER("0002", "参数非法", ErrorCategory.INVALID_ARGUMENT),
    SYSTEM_INTERNAL_ERROR("500", "系统内部异常", ErrorCategory.INTERNAL),
    DB_QUERY_TIMEOUT("501", "数据库查询超时", ErrorCategory.UNAVAILABLE),
    RPC_TIMEOUT("502", "依赖服务响应超时", ErrorCategory.UNAVAILABLE),
    RPC_UNAVAILABLE("504", "依赖服务暂时不可用", ErrorCategory.UNAVAILABLE),
    DB_CONNECTION_BUSY("503", "数据库连接繁忙", ErrorCategory.UNAVAILABLE),
    DUPLICATE_KEY("409", "数据已存在", ErrorCategory.CONFLICT),

    COUPON_TEMPLATE_NOT_FOUND("7001", "券模板不存在", ErrorCategory.NOT_FOUND),
    COUPON_TEMPLATE_INVALID("7002", "券模板不可用", ErrorCategory.CONFLICT),
    COUPON_NOT_FOUND("7003", "用户券不存在", ErrorCategory.NOT_FOUND),
    COUPON_STATUS_INVALID("7004", "券状态不允许", ErrorCategory.CONFLICT),
    COUPON_NOT_MATCH_SPU("7005", "券不适用于该商品", ErrorCategory.CONFLICT),
    COUPON_EXPIRED("7006", "券已过期", ErrorCategory.CONFLICT),
    COUPON_BIND_DIFFERENT_ORDER("7007", "券已绑定其他订单", ErrorCategory.CONFLICT),
    LOTTERY_ACTIVITY_NOT_FOUND("7101", "抽奖活动不存在", ErrorCategory.NOT_FOUND),
    LOTTERY_ACTIVITY_INVALID("7102", "抽奖活动不可用", ErrorCategory.CONFLICT),
    LOTTERY_LIMIT_EXCEEDED("7103", "抽奖次数已达上限", ErrorCategory.CONFLICT),
    LOTTERY_PRIZE_SOLD_OUT("7104", "奖品已抽完", ErrorCategory.CONFLICT),
    DRAW_REQUEST_DUPLICATE("7105", "抽奖请求重复", ErrorCategory.CONFLICT),
    ORDER_COUPON_STATUS_INVALID("4101", "订单券状态非法", ErrorCategory.CONFLICT),
    COUPON_RESERVATION_CONFLICT("4102", "券预留冲突（同一 orderId 不同 fingerprint）", ErrorCategory.CONFLICT),
    ORDER_CREATION_PROTOCOL_CONFLICT("4103", "创建决策协议冲突（券已确认/使用/恢复，不能按创建失败处理）", ErrorCategory.CONFLICT);

    private final String code;
    private final String info;
    private final ErrorCategory category;
}
