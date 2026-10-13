package com.github.chenzm77.media.domain.asset.model.vo;

import com.github.chenzm77.media.types.enums.ResponseCode;
import com.github.chenzm77.common.exception.AppException;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

public enum MediaUsage {
    AVATAR("avatar", StorageScope.PUBLIC, 5L * 1024 * 1024, "image/jpeg", "image/png", "image/webp"),
    PRODUCT_IMAGE("product", StorageScope.PUBLIC, 10L * 1024 * 1024, "image/jpeg", "image/png", "image/webp"),
    REFUND_EVIDENCE("refund", StorageScope.PRIVATE, 10L * 1024 * 1024,
            "image/jpeg", "image/png", "image/webp");

    private final String objectPath;
    private final StorageScope storageScope;
    private final long maxSize;
    private final Set<String> allowedContentTypes;

    MediaUsage(String objectPath, StorageScope storageScope, long maxSize, String... allowedContentTypes) {
        this.objectPath = objectPath;
        this.storageScope = storageScope;
        this.maxSize = maxSize;
        this.allowedContentTypes = new HashSet<>(Arrays.asList(allowedContentTypes));
    }

    public static MediaUsage fromCode(String code) {
        if (code == null) {
            throw new AppException(
                    ResponseCode.PARAM_ERROR.getCode(),
                    "媒体用途不能为空",
                    ResponseCode.PARAM_ERROR.getCategory());
        }
        try {
            return valueOf(code.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new AppException(
                    ResponseCode.PARAM_ERROR.getCode(),
                    "不支持的媒体用途",
                    ResponseCode.PARAM_ERROR.getCategory());
        }
    }

    public void validate(String contentType, long size) {
        String normalizedType = normalizeContentType(contentType);
        if (!allowedContentTypes.contains(normalizedType)) {
            throw new AppException(
                    ResponseCode.FILE_TYPE_NOT_ALLOWED.getCode(),
                    ResponseCode.FILE_TYPE_NOT_ALLOWED.getInfo(),
                    ResponseCode.FILE_TYPE_NOT_ALLOWED.getCategory());
        }
        if (size <= 0 || size > maxSize) {
            throw new AppException(
                    ResponseCode.FILE_TOO_LARGE.getCode(),
                    ResponseCode.FILE_TOO_LARGE.getInfo(),
                    ResponseCode.FILE_TOO_LARGE.getCategory());
        }
    }

    public String getObjectPath() {
        return objectPath;
    }

    public StorageScope getStorageScope() {
        return storageScope;
    }

    public static String normalizeContentType(String contentType) {
        if (contentType == null)
            return "";
        int separator = contentType.indexOf(';');
        String value = separator < 0 ? contentType : contentType.substring(0, separator);
        return value.trim().toLowerCase(Locale.ROOT);
    }
}
