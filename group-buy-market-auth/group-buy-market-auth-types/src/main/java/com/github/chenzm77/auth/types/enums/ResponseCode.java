package com.github.chenzm77.auth.types.enums;

import lombok.AllArgsConstructor;
import lombok.Getter;

@Getter
@AllArgsConstructor
public enum ResponseCode {

    SUCCESS("0000", "成功"),
    PARAM_ERROR("0001", "参数错误"),

    USER_NOT_FOUND("1001", "用户不存在"),
    USER_BANNED("1002", "用户已禁用"),
    USER_ALREADY_EXISTS("1003", "用户已存在"),

    VERIFY_CODE_ERROR("3001", "验证码错误"),
    VERIFY_CODE_SEND_ERROR("3002", "验证码发送失败"),

    UNAUTHORIZED("401", "用户未登录"),
    SESSION_EXPIRED("4002", "会话已过期"),
    REFRESH_TOKEN_INVALID("4003", "刷新令牌无效，请重新登录"),

    SYSTEM_ERROR("500", "系统异常"),
    DB_QUERY_TIMEOUT("501", "数据库查询超时"),
    RPC_TIMEOUT("502", "依赖服务响应超时"),
    DB_CONNECTION_BUSY("503", "数据库连接繁忙，请稍后重试"),
    DUPLICATE_KEY("409", "数据已存在"),

    RPC_CONTEXT_ERROR("5001", "RPC上下文异常"),
    UNKNOWN_ERROR("9999", "未知错误");

    private final String code;
    private final String info;
}
