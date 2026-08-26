package com.github.chenzm77.media.domain.asset.model.vo;

import lombok.Value;

@Value
public class DownloadAuthorization {
    String downloadUrl;
    long expiresAt;
}