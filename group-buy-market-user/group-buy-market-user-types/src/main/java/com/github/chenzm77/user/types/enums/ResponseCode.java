package com.github.chenzm77.user.types.enums;

import com.github.chenzm77.common.enums.ErrorCategory;

import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public enum ResponseCode {

    SUCCESS("0000", "成功", ErrorCategory.SUCCESS),
    PARAM_ERROR("0001", "参数错误", ErrorCategory.INVALID_ARGUMENT),

    USER_NOT_FOUND("1001", "用户不存在", ErrorCategory.NOT_FOUND),
    USER_BANNED("1002", "用户已禁用", ErrorCategory.FORBIDDEN),
    ADMIN_REQUIRED("ADMIN_REQUIRED", "需要管理员身份", ErrorCategory.FORBIDDEN),
    USER_ALREADY_EXISTS("1003", "用户已存在", ErrorCategory.CONFLICT),

    ADDRESS_NOT_FOUND("2001", "地址不存在", ErrorCategory.NOT_FOUND),

    VERIFY_CODE_ERROR("3001", "验证码错误", ErrorCategory.INVALID_ARGUMENT),
    VERIFY_CODE_TOO_FREQUENT("3002", "验证码发送过于频繁", ErrorCategory.CONFLICT),

    TOKEN_REVOKED("4001", "Token已失效", ErrorCategory.UNAUTHENTICATED),
    SESSION_EXPIRED("4002", "会话已过期", ErrorCategory.UNAUTHENTICATED),

    SYSTEM_ERROR("500", "系统异常", ErrorCategory.INTERNAL),
    DB_QUERY_TIMEOUT("501", "数据库查询超时", ErrorCategory.UNAVAILABLE),
    RPC_TIMEOUT("502", "依赖服务响应超时", ErrorCategory.UNAVAILABLE),
    RPC_UNAVAILABLE("504", "依赖服务暂时不可用", ErrorCategory.UNAVAILABLE),
    DB_CONNECTION_BUSY("503", "数据库连接繁忙，请稍后重试", ErrorCategory.UNAVAILABLE),
    DUPLICATE_KEY("409", "数据已存在", ErrorCategory.CONFLICT),

    UNKNOWN_ERROR("9999", "未知错误", ErrorCategory.INTERNAL);

    private final String code;
    private final String info;
    private final ErrorCategory category;
}
