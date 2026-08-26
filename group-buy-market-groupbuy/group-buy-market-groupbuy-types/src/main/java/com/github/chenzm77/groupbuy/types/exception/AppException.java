package com.github.chenzm77.groupbuy.types.exception;

import com.github.chenzm77.groupbuy.types.enums.ErrorCategory;
import com.github.chenzm77.groupbuy.types.enums.ResponseCode;
import lombok.Getter;

@Getter
public class AppException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final String code;
    private final String info;
    private final ErrorCategory category;

    public AppException(String code, String info) {
        this(code, info, resolveCategory(code));
    }

    public AppException(String code, String info, ErrorCategory category) {
        super(info);
        this.code = code;
        this.info = info;
        this.category = category;
    }

    public AppException(String info) {
        this(ResponseCode.SYSTEM_ERROR, info);
    }

    public AppException(ResponseCode rc) {
        this(rc.getCode(), rc.getInfo(), rc.getCategory());
    }

    public AppException(ResponseCode rc, String info) {
        this(rc.getCode(), info, rc.getCategory());
    }

    private static ErrorCategory resolveCategory(String code) {
        for (ResponseCode responseCode : ResponseCode.values()) {
            if (responseCode.getCode().equals(code)) return responseCode.getCategory();
        }
        return ErrorCategory.INTERNAL;
    }
}
