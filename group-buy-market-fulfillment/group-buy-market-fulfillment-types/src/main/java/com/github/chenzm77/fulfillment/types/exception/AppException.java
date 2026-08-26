package com.github.chenzm77.fulfillment.types.exception;

import com.github.chenzm77.fulfillment.types.enums.ErrorCategory;
import com.github.chenzm77.fulfillment.types.enums.ResponseCode;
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

    public AppException(ResponseCode responseCode) {
        this(responseCode.getCode(), responseCode.getInfo(), responseCode.getCategory());
    }

    public AppException(ResponseCode responseCode, String info) {
        this(responseCode.getCode(), info, responseCode.getCategory());
    }

    private static ErrorCategory resolveCategory(String code) {
        for (ResponseCode responseCode : ResponseCode.values()) {
            if (responseCode.getCode().equals(code)) return responseCode.getCategory();
        }
        return ErrorCategory.INTERNAL;
    }
}
