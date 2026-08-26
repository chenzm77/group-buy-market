package com.github.chenzm77.media.domain.acl;

import com.github.chenzm77.media.domain.asset.model.vo.DownloadAuthorization;
import com.github.chenzm77.media.domain.asset.model.vo.StorageScope;
import com.github.chenzm77.media.domain.asset.model.vo.StorageObjectMetadata;
import com.github.chenzm77.media.domain.asset.model.vo.UploadAuthorization;

public interface ObjectStorageProvider {

    UploadAuthorization authorizeUpload(StorageScope storageScope, String objectKey, String contentType);

    StorageObjectMetadata inspect(StorageScope storageScope, String objectKey);

    String publicUrl(StorageScope storageScope, String objectKey);

    DownloadAuthorization authorizeDownload(StorageScope storageScope, String objectKey);

    void delete(StorageScope storageScope, String objectKey);
}