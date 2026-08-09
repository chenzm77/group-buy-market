package com.github.chenzm77.marketing.types.exception;

import com.github.chenzm77.marketing.types.enums.ResponseCode;

public class AppException extends RuntimeException {

    private final String code;

    public AppException(String code, String message) {
        super(message);
        this.code = code;
    }

    public AppException(ResponseCode responseCode) {
        super(responseCode.getInfo());
        this.code = responseCode.getCode();
    }

    public String getCode() {
        return code;
    }
}
