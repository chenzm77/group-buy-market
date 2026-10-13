package com.github.chenzm77.search.types.enums;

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
    ES_INDEX_SAVE_ERROR("510", "商品索引同步失败", ErrorCategory.UNAVAILABLE),
    ES_INDEX_DELETE_ERROR("511", "商品索引删除失败", ErrorCategory.UNAVAILABLE),
    ES_INDEX_QUERY_ERROR("512", "商品索引查询失败", ErrorCategory.UNAVAILABLE),
    MQ_EVENT_PUBLISH_ERROR("520", "领域事件发布失败", ErrorCategory.UNAVAILABLE),
    MQ_EVENT_TOPIC_NOT_FOUND("521", "领域事件Topic未配置", ErrorCategory.INTERNAL);

    private final String code;
    private final String info;
    private final ErrorCategory category;
}
