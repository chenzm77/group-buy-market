package com.github.chenzm77.media.domain.service.impl;

import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.media.domain.asset.model.aggregate.MediaAsset;
import com.github.chenzm77.media.domain.asset.model.vo.StorageObjectMetadata;
import com.github.chenzm77.media.domain.asset.model.vo.UploadRequest;
import com.github.chenzm77.media.domain.asset.repository.MediaAssetRepository;
import com.github.chenzm77.media.domain.service.MediaDomainService;
import com.github.chenzm77.media.types.enums.ResponseCode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class MediaDomainServiceImpl implements MediaDomainService {

    private final MediaAssetRepository mediaAssetRepository;

    @Override
    public MediaAsset createPendingAsset(Long ownerId, UploadRequest request) {
        MediaAsset asset = MediaAsset.create(ownerId, request);
        mediaAssetRepository.save(asset);
        return asset;
    }

    @Override
    public MediaAsset requireOwnedAsset(Long ownerId, String assetId) {
        if (assetId == null || assetId.trim().isEmpty()) {
            throw new AppException(
                    ResponseCode.PARAM_ERROR.getCode(),
                    "assetId 不能为空",
                    ResponseCode.PARAM_ERROR.getCategory());
        }
        MediaAsset asset = mediaAssetRepository.findById(assetId);
        if (asset == null) {
            log.debug("event=media.asset.not_found");
            throw new AppException(
                    ResponseCode.ASSET_NOT_FOUND.getCode(),
                    ResponseCode.ASSET_NOT_FOUND.getInfo(),
                    ResponseCode.ASSET_NOT_FOUND.getCategory());
        }
        asset.assertOwner(ownerId);
        return asset;
    }

    @Override
    public void activateAsset(MediaAsset asset, StorageObjectMetadata metadata, String publicUrl) {
        if (asset.activate(metadata, publicUrl)) {
            mediaAssetRepository.update(asset);
            log.info("event=media.upload_confirm.staged assetId={} userId={}", asset.getAssetId(), asset.getOwnerId());
        }
    }

    @Override
    public void markAssetDeleted(MediaAsset asset) {
        if (asset.delete()) {
            mediaAssetRepository.update(asset);
            log.info("event=media.delete.staged assetId={} userId={}", asset.getAssetId(), asset.getOwnerId());
        }
    }
}
