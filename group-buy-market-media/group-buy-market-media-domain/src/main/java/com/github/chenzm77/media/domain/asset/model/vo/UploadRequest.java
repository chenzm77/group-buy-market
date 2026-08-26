package com.github.chenzm77.media.domain.asset.model.vo;

import com.github.chenzm77.media.types.enums.ResponseCode;
import com.github.chenzm77.media.types.exception.AppException;
import lombok.Value;

@Value
public class UploadRequest {
    String fileName;
    String contentType;
    long size;
    MediaUsage usage;

    public UploadRequest(String fileName, String contentType, long size, MediaUsage usage) {
        if (fileName == null || fileName.trim().isEmpty() || fileName.length() > 255
                || fileName.contains("/") || fileName.contains("\\")) {
            throw new AppException(ResponseCode.FILE_NAME_INVALID);
        }
        if (usage == null) {
            throw new AppException(ResponseCode.PARAM_ERROR, "媒体用途不能为空");
        }
        String normalizedType = MediaUsage.normalizeContentType(contentType);
        usage.validate(normalizedType, size);
        this.fileName = fileName.trim();
        this.contentType = normalizedType;
        this.size = size;
        this.usage = usage;
    }

    public String fileExtension() {
        switch (contentType) {
            case "image/jpeg": return "jpg";
            case "image/png": return "png";
            case "image/webp": return "webp";
            default: throw new AppException(ResponseCode.FILE_TYPE_NOT_ALLOWED);
        }
    }
}