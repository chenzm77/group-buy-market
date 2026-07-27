package com.github.chenzm77.groupbuy.types.exception;

import com.github.chenzm77.groupbuy.types.enums.ResponseCode;
import lombok.Getter;

@Getter
public class AppException extends RuntimeException {

    private final String code;

    public AppException(String code, String message) {
        super(message);
        this.code = code;
    }

    public AppException(String message) {
        super(message);
        this.code = ResponseCode.SYSTEM_ERROR.getCode();
    }

    public AppException(ResponseCode rc) {
        super(rc.getInfo());
        this.code = rc.getCode();
    }
}
