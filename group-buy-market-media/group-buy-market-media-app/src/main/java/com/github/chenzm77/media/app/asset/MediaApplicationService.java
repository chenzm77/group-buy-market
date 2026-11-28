package com.github.chenzm77.media.app.asset;

import com.github.chenzm77.media.api.dto.ConfirmUploadCommandDTO;
import com.github.chenzm77.media.api.dto.CreateDownloadUrlRequestDTO;
import com.github.chenzm77.media.api.dto.CreateUploadCommandDTO;
import com.github.chenzm77.media.api.dto.DeleteMediaAssetCommandDTO;
import com.github.chenzm77.media.api.dto.DownloadUrlDTO;
import com.github.chenzm77.media.api.dto.UploadConfirmationDTO;
import com.github.chenzm77.media.api.dto.UploadTicketDTO;
import com.github.chenzm77.media.app.acl.ObjectStorageProvider;
import com.github.chenzm77.media.app.acl.SignedUrl;
import com.github.chenzm77.media.domain.asset.model.aggregate.MediaAsset;
import com.github.chenzm77.media.domain.asset.model.vo.MediaAssetStatus;
import com.github.chenzm77.media.domain.asset.model.vo.MediaUsage;
import com.github.chenzm77.media.domain.asset.model.vo.StorageObjectMetadata;
import com.github.chenzm77.media.domain.asset.model.vo.StorageScope;
import com.github.chenzm77.media.domain.asset.model.vo.UploadRequest;
import com.github.chenzm77.media.domain.service.MediaDomainService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Slf4j
@RequiredArgsConstructor
public class MediaApplicationService {

    private final MediaDomainService mediaDomainService;
    private final ObjectStorageProvider objectStorageProvider;

    @Transactional
    public UploadTicketDTO createUpload(Long ownerId, CreateUploadCommandDTO request) {
        UploadRequest uploadRequest = new UploadRequest(request.getFileName(), request.getContentType(),
                request.getSize() == null ? 0L : request.getSize(), MediaUsage.fromCode(request.getUsage()));
        MediaAsset asset = mediaDomainService.createPendingAsset(ownerId, uploadRequest);
        SignedUrl authorization = objectStorageProvider.authorizeUpload(
                asset.getStorageScope(), asset.getObjectKey(), asset.getContentType());
        log.info("event=media.upload_ticket.created assetId={} userId={} scope={}",
                asset.getAssetId(), ownerId, asset.getStorageScope());
        return UploadTicketDTO.builder()
                .assetId(asset.getAssetId())
                .uploadUrl(authorization.url())
                .expiresAt(authorization.expiresAt())
                .requiredHeaders(authorization.requiredHeaders())
                .build();
    }

    @Transactional
    public UploadConfirmationDTO confirmUpload(Long ownerId, ConfirmUploadCommandDTO request) {
        MediaAsset asset = mediaDomainService.requireOwnedAsset(ownerId, request.getAssetId());
        if (asset.getStatus() == MediaAssetStatus.ACTIVE) {
            log.debug("event=media.upload_confirm.reused assetId={} userId={}", asset.getAssetId(), ownerId);
        } else {
            StorageObjectMetadata metadata = objectStorageProvider.inspect(asset.getStorageScope(), asset.getObjectKey());
            String publicUrl = asset.getStorageScope() == StorageScope.PUBLIC
                    ? objectStorageProvider.publicUrl(asset.getStorageScope(), asset.getObjectKey()) : null;
            mediaDomainService.activateAsset(asset, metadata, publicUrl);
        }
        return UploadConfirmationDTO.builder()
                .assetId(asset.getAssetId())
                .publicUrl(asset.getPublicUrl())
                .build();
    }

    public DownloadUrlDTO createDownloadUrl(Long ownerId, CreateDownloadUrlRequestDTO request) {
        String assetId = request.getAssetId();
        MediaAsset asset = mediaDomainService.requireOwnedAsset(ownerId, assetId);
        asset.assertPrivateDownloadAllowed();
        log.debug("event=media.download.authorizing assetId={} userId={}", asset.getAssetId(), ownerId);
        SignedUrl authorization = objectStorageProvider.authorizeDownload(asset.getStorageScope(), asset.getObjectKey());
        return DownloadUrlDTO.builder()
                .assetId(assetId)
                .downloadUrl(authorization.url())
                .expiresAt(authorization.expiresAt())
                .build();
    }

    @Transactional
    public void deleteAsset(Long ownerId, DeleteMediaAssetCommandDTO request) {
        MediaAsset asset = mediaDomainService.requireOwnedAsset(ownerId, request.getAssetId());
        if (asset.getStatus() == MediaAssetStatus.DELETED) {
            log.debug("event=media.delete.ignored assetId={} userId={}", asset.getAssetId(), ownerId);
            return;
        }
        objectStorageProvider.delete(asset.getStorageScope(), asset.getObjectKey());
        mediaDomainService.markAssetDeleted(asset);
    }
}
