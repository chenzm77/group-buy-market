package com.github.chenzm77.media.domain.service;

import com.github.chenzm77.media.domain.asset.model.aggregate.MediaAsset;
import com.github.chenzm77.media.domain.asset.model.vo.StorageObjectMetadata;
import com.github.chenzm77.media.domain.asset.model.vo.UploadRequest;

public interface MediaDomainService {

    MediaAsset createPendingAsset(Long ownerId, UploadRequest request);

    MediaAsset requireOwnedAsset(Long ownerId, String assetId);

    void activateAsset(MediaAsset asset, StorageObjectMetadata metadata, String publicUrl);

    void markAssetDeleted(MediaAsset asset);
}
