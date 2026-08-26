package com.github.chenzm77.media.domain.asset.model.vo;

import lombok.Value;

@Value
public class UploadAuthorization {
    String uploadUrl;
    long expiresAt;
}