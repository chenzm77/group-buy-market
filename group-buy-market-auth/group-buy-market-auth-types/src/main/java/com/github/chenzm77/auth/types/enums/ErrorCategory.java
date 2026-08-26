package com.github.chenzm77.auth.types.enums;

/** 网关据此映射 HTTP 状态；类别本身不包含任何 HTTP 语义。 */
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