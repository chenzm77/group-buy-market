package com.github.chenzm77.media.infrastructure.dao.po;

import lombok.Data;

@Data
public class MediaAssetPO {
    private String assetId;
    private Long ownerId;
    private String usage;
    private String storageScope;
    private String originalFileName;
    private String objectKey;
    private String contentType;
    private Long declaredSize;
    private Long actualSize;
    private String status;
    private String etag;
    private String publicUrl;
    private Long createdAt;
    private Long activatedAt;
    private Long deletedAt;
    private Long updatedAt;
    private Long version;
}