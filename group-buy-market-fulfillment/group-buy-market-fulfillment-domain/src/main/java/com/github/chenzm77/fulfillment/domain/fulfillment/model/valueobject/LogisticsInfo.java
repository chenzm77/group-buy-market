package com.github.chenzm77.fulfillment.domain.fulfillment.model.valueobject;

import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.fulfillment.types.enums.ResponseCode;

public record LogisticsInfo(String company, String trackingNumber) {
    public LogisticsInfo {
        if (company == null || company.isBlank() || company.length() > 128
                || trackingNumber == null || trackingNumber.isBlank() || trackingNumber.length() > 128) {
            var code = ResponseCode.INVALID_PARAMETER;
            throw new AppException(code.getCode(), "物流公司和单号必填，最长 128 字符", code.getCategory());
        }
        company = company.strip();
        trackingNumber = trackingNumber.strip();
    }
}
