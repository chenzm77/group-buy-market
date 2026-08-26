package com.github.chenzm77.media.domain.asset.model.vo;

import lombok.Value;

@Value
public class StorageObjectMetadata {
    long size;
    String contentType;
    String etag;
}