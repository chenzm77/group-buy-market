package com.github.chenzm77.media.infrastructure.adapter.repository;

import com.github.chenzm77.media.domain.asset.model.aggregate.MediaAsset;
import com.github.chenzm77.media.domain.asset.model.vo.MediaAssetStatus;
import com.github.chenzm77.media.domain.asset.model.vo.MediaUsage;
import com.github.chenzm77.media.domain.asset.model.vo.StorageScope;
import com.github.chenzm77.media.domain.asset.repository.MediaAssetRepository;
import com.github.chenzm77.media.infrastructure.dao.mapper.MediaAssetMapper;
import com.github.chenzm77.media.infrastructure.dao.po.MediaAssetPO;
import com.github.chenzm77.media.types.enums.ResponseCode;
import com.github.chenzm77.common.exception.AppException;
import org.springframework.stereotype.Repository;

import jakarta.annotation.Resource;

@Repository
public class MediaAssetRepositoryImpl implements MediaAssetRepository {

    @Resource
    private MediaAssetMapper mapper;

    @Override
    public MediaAsset findById(String assetId) {
        MediaAssetPO po = mapper.selectById(assetId);
        return po == null ? null : toDomain(po);
    }

    @Override
    public void save(MediaAsset asset) {
        mapper.insert(toPO(asset));
    }

    @Override
    public void update(MediaAsset asset) {
        if (mapper.update(toPO(asset)) != 1) {
            throw new AppException(
                    ResponseCode.ASSET_CONCURRENT_MODIFICATION.getCode(),
                    ResponseCode.ASSET_CONCURRENT_MODIFICATION.getInfo(),
                    ResponseCode.ASSET_CONCURRENT_MODIFICATION.getCategory());
        }
        asset.setVersion(asset.getVersion() + 1);
    }

    private MediaAsset toDomain(MediaAssetPO po) {
        return MediaAsset.builder()
                .assetId(po.getAssetId()).ownerId(po.getOwnerId())
                .usage(MediaUsage.valueOf(po.getUsage())).originalFileName(po.getOriginalFileName())
                .storageScope(StorageScope.valueOf(po.getStorageScope()))
                .objectKey(po.getObjectKey()).contentType(po.getContentType())
                .declaredSize(po.getDeclaredSize()).actualSize(po.getActualSize())
                .status(MediaAssetStatus.valueOf(po.getStatus())).etag(po.getEtag())
                .publicUrl(po.getPublicUrl()).createdAt(po.getCreatedAt())
                .activatedAt(po.getActivatedAt()).deletedAt(po.getDeletedAt())
                .updatedAt(po.getUpdatedAt()).version(po.getVersion())
                .build();
    }

    private MediaAssetPO toPO(MediaAsset asset) {
        MediaAssetPO po = new MediaAssetPO();
        po.setAssetId(asset.getAssetId()); po.setOwnerId(asset.getOwnerId());
        po.setUsage(asset.getUsage().name()); po.setOriginalFileName(asset.getOriginalFileName());
        po.setStorageScope(asset.getStorageScope().name());
        po.setObjectKey(asset.getObjectKey()); po.setContentType(asset.getContentType());
        po.setDeclaredSize(asset.getDeclaredSize()); po.setActualSize(asset.getActualSize());
        po.setStatus(asset.getStatus().name()); po.setEtag(asset.getEtag());
        po.setPublicUrl(asset.getPublicUrl()); po.setCreatedAt(asset.getCreatedAt());
        po.setActivatedAt(asset.getActivatedAt()); po.setDeletedAt(asset.getDeletedAt());
        po.setUpdatedAt(asset.getUpdatedAt()); po.setVersion(asset.getVersion());
        return po;
    }
}
