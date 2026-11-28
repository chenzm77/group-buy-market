package com.github.chenzm77.media.app.acl;

import com.github.chenzm77.media.domain.asset.model.vo.StorageScope;
import com.github.chenzm77.media.domain.asset.model.vo.StorageObjectMetadata;

public interface ObjectStorageProvider {

    SignedUrl authorizeUpload(StorageScope storageScope, String objectKey, String contentType);

    StorageObjectMetadata inspect(StorageScope storageScope, String objectKey);

    String publicUrl(StorageScope storageScope, String objectKey);

    SignedUrl authorizeDownload(StorageScope storageScope, String objectKey);

    void delete(StorageScope storageScope, String objectKey);
}
