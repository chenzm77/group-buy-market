package com.github.chenzm77.media.types.exception;

import com.github.chenzm77.media.types.enums.ErrorCategory;
import com.github.chenzm77.media.types.enums.ResponseCode;
import lombok.Getter;

@Getter
public class AppException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    private final String code;
    private final String info;
    private final ErrorCategory category;

    public AppException(ResponseCode responseCode) {
        this(responseCode, responseCode.getInfo());
    }

    public AppException(ResponseCode responseCode, String info) {
        super(info);
        this.code = responseCode.getCode();
        this.info = info;
        this.category = responseCode.getCategory();
    }
}