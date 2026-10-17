package com.github.chenzm77.media.domain.asset.model.aggregate;

import com.github.chenzm77.media.domain.asset.model.vo.MediaAssetStatus;
import com.github.chenzm77.media.domain.asset.model.vo.MediaUsage;
import com.github.chenzm77.media.domain.asset.model.vo.StorageScope;
import com.github.chenzm77.media.domain.asset.model.vo.StorageObjectMetadata;
import com.github.chenzm77.media.domain.asset.model.vo.UploadRequest;
import com.github.chenzm77.media.types.enums.ResponseCode;
import com.github.chenzm77.common.exception.AppException;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.io.Serializable;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.UUID;

@Slf4j
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MediaAsset implements Serializable {
    private static final long serialVersionUID = 1L;
    private static final DateTimeFormatter MONTH_PATH = DateTimeFormatter.ofPattern("yyyy/MM").withZone(ZoneOffset.UTC);

    private String assetId;
    private Long ownerId;
    private MediaUsage usage;
    private StorageScope storageScope;
    private String originalFileName;
    private String objectKey;
    private String contentType;
    private Long declaredSize;
    private Long actualSize;
    private MediaAssetStatus status;
    private String etag;
    private String publicUrl;
    private Long createdAt;
    private Long activatedAt;
    private Long deletedAt;
    private Long updatedAt;
    private Long version;

    public static MediaAsset create(Long ownerId, UploadRequest request) {
        if (ownerId == null) {
            throw new AppException(
                    ResponseCode.UNAUTHORIZED.getCode(),
                    ResponseCode.UNAUTHORIZED.getInfo(),
                    ResponseCode.UNAUTHORIZED.getCategory());
        }
        long now = Instant.now().getEpochSecond();
        String assetId = UUID.randomUUID().toString();
        String objectKey = "media/" + request.getUsage().getObjectPath() + "/"
                + MONTH_PATH.format(Instant.ofEpochSecond(now)) + "/" + assetId + "." + request.fileExtension();
        return MediaAsset.builder()
                .assetId(assetId)
                .ownerId(ownerId)
                .usage(request.getUsage())
                .storageScope(request.getUsage().getStorageScope())
                .originalFileName(request.getFileName())
                .objectKey(objectKey)
                .contentType(request.getContentType())
                .declaredSize(request.getSize())
                .status(MediaAssetStatus.PENDING)
                .createdAt(now)
                .updatedAt(now)
                .version(0L)
                .build();
    }

    public boolean activate(StorageObjectMetadata metadata, String publicUrl) {
        if (status == MediaAssetStatus.ACTIVE)
            return false;
        mustBe(MediaAssetStatus.PENDING);
        String actualContentType = MediaUsage.normalizeContentType(metadata.getContentType());
        if (!declaredSize.equals(metadata.getSize()) || !contentType.equals(actualContentType)) {
            log.warn("event=media.upload.rejected reason=metadata_mismatch assetId={}", assetId);
            throw new AppException(
                    ResponseCode.OBJECT_METADATA_MISMATCH.getCode(),
                    ResponseCode.OBJECT_METADATA_MISMATCH.getInfo(),
                    ResponseCode.OBJECT_METADATA_MISMATCH.getCategory());
        }
        long now = Instant.now().getEpochSecond();
        this.actualSize = metadata.getSize();
        this.etag = metadata.getEtag();
        this.publicUrl = storageScope == StorageScope.PUBLIC ? publicUrl : null;
        this.status = MediaAssetStatus.ACTIVE;
        this.activatedAt = now;
        this.updatedAt = now;
        return true;
    }

    public boolean delete() {
        if (status == MediaAssetStatus.DELETED)
            return false;
        long now = Instant.now().getEpochSecond();
        this.status = MediaAssetStatus.DELETED;
        this.deletedAt = now;
        this.updatedAt = now;
        return true;
    }

    public void assertOwner(Long currentUserId) {
        if (currentUserId == null || !currentUserId.equals(ownerId)) {
            log.warn("event=media.asset.access_denied assetId={} userId={}", assetId, currentUserId);
            throw new AppException(
                    ResponseCode.ASSET_ACCESS_DENIED.getCode(),
                    ResponseCode.ASSET_ACCESS_DENIED.getInfo(),
                    ResponseCode.ASSET_ACCESS_DENIED.getCategory());
        }
    }

    public void assertPrivateDownloadAllowed() {
        mustBe(MediaAssetStatus.ACTIVE);
        if (storageScope != StorageScope.PRIVATE) {
            throw new AppException(
                    ResponseCode.ASSET_NOT_PRIVATE.getCode(),
                    ResponseCode.ASSET_NOT_PRIVATE.getInfo(),
                    ResponseCode.ASSET_NOT_PRIVATE.getCategory());
        }
    }

    private void mustBe(MediaAssetStatus expected) {
        if (status != expected) {
            throw new AppException(
                    ResponseCode.ASSET_STATUS_INVALID.getCode(),
                    ResponseCode.ASSET_STATUS_INVALID.getInfo(),
                    ResponseCode.ASSET_STATUS_INVALID.getCategory());
        }
    }
}
