package com.github.chenzm77.fulfillment.types.exception;

import com.github.chenzm77.fulfillment.types.enums.ResponseCode;
import lombok.Getter;

@Getter
public class AppException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    private final String code;

    public AppException(String code, String message) {
        super(message);
        this.code = code;
    }

    public AppException(ResponseCode responseCode) {
        super(responseCode.getInfo());
        this.code = responseCode.getCode();
    }
}
