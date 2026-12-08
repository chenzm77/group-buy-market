package com.github.chenzm77.goods.types.enums;

import com.github.chenzm77.common.enums.ErrorCategory;

import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public enum ResponseCode {
    SUCCESS("0000", "成功", ErrorCategory.SUCCESS),
    SYSTEM_ERROR("0001", "系统异常", ErrorCategory.INTERNAL),
    INVALID_PARAMETER("0002", "参数非法", ErrorCategory.INVALID_ARGUMENT),

    SPU_NOT_FOUND("1001", "商品不存在", ErrorCategory.NOT_FOUND),
    SKU_NOT_FOUND("1002", "SKU不存在", ErrorCategory.NOT_FOUND),
    ACTIVITY_NOT_FOUND("2001", "活动不存在", ErrorCategory.NOT_FOUND),
    ACTIVITY_ITEM_NOT_FOUND("2002", "活动商品不存在", ErrorCategory.NOT_FOUND),
    ACTIVITY_INVALID("2003", "活动无效", ErrorCategory.CONFLICT),
    PRODUCT_NOT_SALEABLE("3001", "商品不可售", ErrorCategory.CONFLICT),
    PRODUCT_DETAIL_BUSY("3003", "商品详情繁忙，请稍后重试", ErrorCategory.UNAVAILABLE),
    PRICE_INVALID("3002", "价格非法", ErrorCategory.INVALID_ARGUMENT),

    SYSTEM_INTERNAL_ERROR("500", "系统内部异常", ErrorCategory.INTERNAL),
    DB_QUERY_TIMEOUT("501", "数据库查询超时", ErrorCategory.UNAVAILABLE),
    RPC_TIMEOUT("502", "依赖服务响应超时", ErrorCategory.UNAVAILABLE),
    RPC_UNAVAILABLE("504", "依赖服务暂时不可用", ErrorCategory.UNAVAILABLE),
    DB_CONNECTION_BUSY("503", "数据库连接繁忙", ErrorCategory.UNAVAILABLE),
    DUPLICATE_KEY("409", "数据已存在", ErrorCategory.CONFLICT),
    MQ_EVENT_PUBLISH_ERROR("520", "领域事件发布失败", ErrorCategory.UNAVAILABLE),
    MQ_EVENT_TOPIC_NOT_FOUND("521", "领域事件Topic未配置", ErrorCategory.INTERNAL),
    SPEC_KEY_NOT_FOUND("600", "规格维度不存在", ErrorCategory.NOT_FOUND),
    SPEC_VALUE_NOT_FOUND("601", "规格值不存在", ErrorCategory.NOT_FOUND),
    SKU_SPEC_INVALID("602", "SKU规格组合非法", ErrorCategory.INVALID_ARGUMENT),
    SKU_SPEC_DUPLICATED("603", "SKU规格组合重复", ErrorCategory.CONFLICT);

    private final String code;
    private final String info;
    private final ErrorCategory category;
}
