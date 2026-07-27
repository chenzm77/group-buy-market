package com.github.chenzm77.goods.types.enums;

import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public enum ResponseCode {
    SUCCESS("0000", "成功"),
    SYSTEM_ERROR("0001", "系统异常"),
    INVALID_PARAMETER("0002", "参数非法"),

    SPU_NOT_FOUND("1001", "商品不存在"),
    SKU_NOT_FOUND("1002", "SKU不存在"),
    ACTIVITY_NOT_FOUND("2001", "活动不存在"),
    ACTIVITY_ITEM_NOT_FOUND("2002", "活动商品不存在"),
    PRODUCT_NOT_SALEABLE("3001", "商品不可售"),
    PRICE_INVALID("3002", "价格非法"),

    SYSTEM_INTERNAL_ERROR("500", "系统内部异常"),
    DB_QUERY_TIMEOUT("501", "数据库查询超时"),
    RPC_TIMEOUT("502", "依赖服务响应超时"),
    DB_CONNECTION_BUSY("503", "数据库连接繁忙"),
    DUPLICATE_KEY("409", "数据已存在"),
    ES_INDEX_SAVE_ERROR("510", "商品索引同步失败"),
    ES_INDEX_DELETE_ERROR("511", "商品索引删除失败"),
    ES_INDEX_QUERY_ERROR("512", "商品索引查询失败"),
    MQ_EVENT_PUBLISH_ERROR("520", "领域事件发布失败"),
    MQ_EVENT_TOPIC_NOT_FOUND("521", "领域事件Topic未配置"),
    SPEC_KEY_NOT_FOUND("600", "规格维度不存在"),
    SPEC_VALUE_NOT_FOUND("601", "规格值不存在"),
    SKU_SPEC_INVALID("602", "SKU规格组合非法"),
    SKU_SPEC_DUPLICATED("603", "SKU规格组合重复");

    private final String code;
    private final String info;
}
