package com.github.chenzm77.order.types.enums;

import com.github.chenzm77.common.enums.ErrorCategory;

import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public enum ResponseCode {

    SUCCESS("0000", "成功", ErrorCategory.SUCCESS),
    SYSTEM_ERROR("0001", "系统异常", ErrorCategory.INTERNAL),
    INVALID_PARAMETER("0002", "参数非法", ErrorCategory.INVALID_ARGUMENT),

    PRICE_CHANGED("PRICE_CHANGED", "商品价格已变化，请刷新后重新下单", ErrorCategory.CONFLICT),

    ORDER_NOT_FOUND("1001", "订单不存在", ErrorCategory.NOT_FOUND),
    ORDER_STATUS_INVALID("1002", "订单状态不允许此操作", ErrorCategory.CONFLICT),
    ORDER_ACCESS_DENIED("1003", "无权访问或操作该订单", ErrorCategory.FORBIDDEN),

    PRODUCT_NOT_FOUND("2001", "商品不存在", ErrorCategory.NOT_FOUND),
    SKU_NOT_FOUND("2002", "SKU不存在", ErrorCategory.NOT_FOUND),

    STOCK_INSUFFICIENT("3001", "库存不足", ErrorCategory.CONFLICT),
    QUOTA_INSUFFICIENT("3002", "活动限额不足", ErrorCategory.CONFLICT),

    TEAM_FULL("4001", "团已满", ErrorCategory.CONFLICT),
    ACTIVITY_INVALID("4002", "活动无效", ErrorCategory.CONFLICT),

    REQUEST_DUPLICATE("5001", "重复请求", ErrorCategory.CONFLICT),

    SYSTEM_INTERNAL_ERROR("500", "系统内部异常", ErrorCategory.INTERNAL),
    DB_QUERY_TIMEOUT("501", "数据库查询超时", ErrorCategory.UNAVAILABLE),
    RPC_TIMEOUT("502", "依赖服务响应超时", ErrorCategory.UNAVAILABLE),
    RPC_UNAVAILABLE("504", "依赖服务暂时不可用", ErrorCategory.UNAVAILABLE),
    DB_CONNECTION_BUSY("503", "数据库连接繁忙", ErrorCategory.UNAVAILABLE),
    DUPLICATE_KEY("409", "数据已存在", ErrorCategory.CONFLICT),
    IDEMPOTENCY_CONFLICT("0006", "同一 requestId 携带不同业务参数", ErrorCategory.CONFLICT),
    ORDER_CREATION_PROCESSING("0007", "订单创建处理中，请稍后重试", ErrorCategory.CONFLICT),
    ORDER_CREATION_ABORTED("0008", "订单创建已终止（可换 requestId 重试）", ErrorCategory.CONFLICT),
    ORDER_CREATION_LEASE_LOST("0009", "订单创建流程租约失效", ErrorCategory.CONFLICT),
    ORDER_CREATION_RATE_LIMITED("0010", "下单请求繁忙，请使用原 requestId 稍后重试", ErrorCategory.UNAVAILABLE);

    private final String code;
    private final String info;
    private final ErrorCategory category;
}
