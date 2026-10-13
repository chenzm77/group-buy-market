package com.github.chenzm77.common.enums;

/** 跨服务共用的错误分类；业务错误码仍由各服务的 ResponseCode 定义。 */
public enum ErrorCategory {
    SUCCESS,
    INVALID_ARGUMENT,
    UNAUTHENTICATED,
    FORBIDDEN,
    NOT_FOUND,
    CONFLICT,
    INTERNAL,
    UNAVAILABLE
}
