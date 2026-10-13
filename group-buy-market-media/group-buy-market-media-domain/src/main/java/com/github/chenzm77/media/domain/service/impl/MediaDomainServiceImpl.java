package com.github.chenzm77.media.domain.service.impl;

import com.github.chenzm77.media.domain.acl.ObjectStorageProvider;
import com.github.chenzm77.media.domain.asset.model.aggregate.MediaAsset;
import com.github.chenzm77.media.domain.asset.model.vo.DownloadAuthorization;
import com.github.chenzm77.media.domain.asset.model.vo.MediaAssetStatus;
import com.github.chenzm77.media.domain.asset.model.vo.StorageScope;
import com.github.chenzm77.media.domain.asset.model.vo.StorageObjectMetadata;
import com.github.chenzm77.media.domain.asset.model.vo.UploadAuthorization;
import com.github.chenzm77.media.domain.asset.model.vo.UploadRequest;
import com.github.chenzm77.media.domain.asset.model.vo.UploadTicket;
import com.github.chenzm77.media.domain.asset.repository.MediaAssetRepository;
import com.github.chenzm77.media.domain.service.MediaDomainService;
import com.github.chenzm77.media.types.enums.ResponseCode;
import com.github.chenzm77.common.exception.AppException;
import org.springframework.stereotype.Service;

import jakarta.annotation.Resource;

@Service
public class MediaDomainServiceImpl implements MediaDomainService {

    @Resource
    private MediaAssetRepository mediaAssetRepository;
    @Resource
    private ObjectStorageProvider objectStorageProvider;

    @Override
    public UploadTicket createUpload(Long ownerId, UploadRequest request) {
        MediaAsset asset = MediaAsset.create(ownerId, request);
        mediaAssetRepository.save(asset);
        UploadAuthorization authorization = objectStorageProvider.authorizeUpload(
            asset.getStorageScope(), asset.getObjectKey(), asset.getContentType());
        return new UploadTicket(asset, authorization);
    }

    @Override
    public MediaAsset confirmUpload(Long ownerId, String assetId) {
        MediaAsset asset = getRequired(assetId);
        asset.assertOwner(ownerId);
        if (asset.getStatus() == MediaAssetStatus.ACTIVE)
            return asset;
        StorageObjectMetadata metadata = objectStorageProvider.inspect(asset.getStorageScope(), asset.getObjectKey());
        String publicUrl = asset.getStorageScope() == StorageScope.PUBLIC
            ? objectStorageProvider.publicUrl(asset.getStorageScope(), asset.getObjectKey()) : null;
        if (asset.activate(metadata, publicUrl)) {
            mediaAssetRepository.update(asset);
        }
        return asset;
    }

    @Override
    public DownloadAuthorization createDownloadUrl(Long ownerId, String assetId) {
        MediaAsset asset = getRequired(assetId);
        asset.assertOwner(ownerId);
        asset.assertPrivateDownloadAllowed();
        return objectStorageProvider.authorizeDownload(asset.getStorageScope(), asset.getObjectKey());
    }

    @Override
    public void deleteAsset(Long ownerId, String assetId) {
        MediaAsset asset = getRequired(assetId);
        asset.assertOwner(ownerId);
        if (asset.getStatus() == MediaAssetStatus.DELETED) return;
        objectStorageProvider.delete(asset.getStorageScope(), asset.getObjectKey());
        if (asset.delete()) {
            mediaAssetRepository.update(asset);
        }
    }

    private MediaAsset getRequired(String assetId) {
        if (assetId == null || assetId.trim().isEmpty()) {
            throw new AppException(
                    ResponseCode.PARAM_ERROR.getCode(),
                    "assetId 不能为空",
                    ResponseCode.PARAM_ERROR.getCategory());
        }
        MediaAsset asset = mediaAssetRepository.findById(assetId);
        if (asset == null) {
            throw new AppException(
                    ResponseCode.ASSET_NOT_FOUND.getCode(),
                    ResponseCode.ASSET_NOT_FOUND.getInfo(),
                    ResponseCode.ASSET_NOT_FOUND.getCategory());
        }
        return asset;
    }
}
