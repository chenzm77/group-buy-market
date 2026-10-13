package com.github.chenzm77.common.exception;

import com.github.chenzm77.common.enums.ErrorCategory;

/**
 * 所有服务与网关共用的异常契约：成功直接返回业务对象，失败抛出本异常。
 * 不依赖任何服务的 ResponseCode，也不根据业务错误码猜测 category。
 */
public final class AppException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final String code;
    private final String info;
    private final ErrorCategory category;

    public AppException(String code, String info, ErrorCategory category) {
        super(info);
        this.code = code;
        this.info = info;
        this.category = category;
    }

    public String getCode() {
        return code;
    }

    public String getInfo() {
        return info;
    }

    public ErrorCategory getCategory() {
        return category;
    }
}
