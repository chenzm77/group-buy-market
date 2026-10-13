package com.github.chenzm77.media.types.enums;

import com.github.chenzm77.common.enums.ErrorCategory;

import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public enum ResponseCode {

    SUCCESS("0000", "成功", ErrorCategory.SUCCESS),
    PARAM_ERROR("0001", "参数错误", ErrorCategory.INVALID_ARGUMENT),
    UNAUTHORIZED("401", "用户未登录", ErrorCategory.UNAUTHENTICATED),

    ASSET_NOT_FOUND("1001", "媒体资产不存在", ErrorCategory.NOT_FOUND),
    ASSET_ACCESS_DENIED("1002", "无权访问该媒体资产", ErrorCategory.FORBIDDEN),
    ASSET_NOT_PRIVATE("1003", "该媒体资产不是私有资源", ErrorCategory.INVALID_ARGUMENT),
    ASSET_NOT_PUBLIC("1004", "该媒体资产不是公共资源", ErrorCategory.INVALID_ARGUMENT),
    ASSET_STATUS_INVALID("1005", "媒体资产状态不允许当前操作", ErrorCategory.CONFLICT),
    ASSET_CONCURRENT_MODIFICATION("1006", "媒体资产已被并发修改", ErrorCategory.CONFLICT),
    FILE_NAME_INVALID("2001", "文件名不合法", ErrorCategory.INVALID_ARGUMENT),
    FILE_TYPE_NOT_ALLOWED("2002", "不支持的文件类型", ErrorCategory.INVALID_ARGUMENT),
    FILE_TOO_LARGE("2003", "文件大小超过限制", ErrorCategory.INVALID_ARGUMENT),
    OBJECT_NOT_FOUND("3001", "OSS 中未找到上传文件", ErrorCategory.CONFLICT),
    OBJECT_METADATA_MISMATCH("3002", "上传文件与申请信息不一致", ErrorCategory.CONFLICT),

    OSS_SERVICE_ERROR("5001", "对象存储服务暂时不可用", ErrorCategory.UNAVAILABLE),
    DUPLICATE_ASSET("409", "媒体资产已存在", ErrorCategory.CONFLICT),
    RPC_CONTEXT_ERROR("5002", "RPC 上下文异常", ErrorCategory.INTERNAL),
    DB_QUERY_TIMEOUT("501", "数据库查询超时", ErrorCategory.UNAVAILABLE),
    RPC_TIMEOUT("502", "依赖服务响应超时", ErrorCategory.UNAVAILABLE),
    RPC_UNAVAILABLE("504", "依赖服务暂时不可用", ErrorCategory.UNAVAILABLE),
    DB_CONNECTION_BUSY("503", "数据库连接繁忙", ErrorCategory.UNAVAILABLE),
    SYSTEM_ERROR("500", "系统异常", ErrorCategory.INTERNAL);

    private final String code;
    private final String info;
    private final ErrorCategory category;
}
