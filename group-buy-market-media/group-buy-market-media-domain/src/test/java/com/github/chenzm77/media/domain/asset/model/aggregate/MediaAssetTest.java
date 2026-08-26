package com.github.chenzm77.media.domain.asset.model.aggregate;

import com.github.chenzm77.media.domain.asset.model.vo.MediaAssetStatus;
import com.github.chenzm77.media.domain.asset.model.vo.MediaUsage;
import com.github.chenzm77.media.domain.asset.model.vo.StorageScope;
import com.github.chenzm77.media.domain.asset.model.vo.StorageObjectMetadata;
import com.github.chenzm77.media.domain.asset.model.vo.UploadRequest;
import com.github.chenzm77.media.types.enums.ResponseCode;
import com.github.chenzm77.media.types.exception.AppException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MediaAssetTest {

    @Test
    void createsPendingAvatarWithServerControlledObjectKey() {
        MediaAsset asset = MediaAsset.create(1L,
                new UploadRequest("avatar.png", "image/png", 1024L, MediaUsage.AVATAR));

        assertEquals(MediaAssetStatus.PENDING, asset.getStatus());
        assertEquals(Long.valueOf(1L), asset.getOwnerId());
        assertEquals(StorageScope.PUBLIC, asset.getStorageScope());
        assertNotNull(asset.getAssetId());
        assertTrue(asset.getObjectKey().startsWith("media/avatar/"));
        assertTrue(asset.getObjectKey().endsWith(".png"));
    }

        @Test
        void createsPrivateRefundEvidenceWithoutPermanentPublicUrl() {
                MediaAsset asset = MediaAsset.create(1L,
                                new UploadRequest("evidence.png", "image/png", 1024L, MediaUsage.REFUND_EVIDENCE));

                asset.activate(new StorageObjectMetadata(1024L, "image/png", "etag-1"), null);

                assertEquals(StorageScope.PRIVATE, asset.getStorageScope());
                assertEquals(MediaAssetStatus.ACTIVE, asset.getStatus());
                assertEquals(null, asset.getPublicUrl());
        }

    @Test
    void rejectsUnsupportedTypeAndOversizedFile() {
        AppException typeError = assertThrows(AppException.class,
                () -> new UploadRequest("avatar.gif", "image/gif", 1024L, MediaUsage.AVATAR));
        assertEquals(ResponseCode.FILE_TYPE_NOT_ALLOWED.getCode(), typeError.getCode());

        AppException sizeError = assertThrows(AppException.class,
                () -> new UploadRequest("avatar.png", "image/png", 6L * 1024 * 1024, MediaUsage.AVATAR));
        assertEquals(ResponseCode.FILE_TOO_LARGE.getCode(), sizeError.getCode());
    }

    @Test
    void activatesOnlyWhenUploadedMetadataMatchesDeclaration() {
        MediaAsset asset = MediaAsset.create(1L,
                new UploadRequest("avatar.png", "image/png", 1024L, MediaUsage.AVATAR));

        asset.activate(new StorageObjectMetadata(1024L, "image/png", "etag-1"),
                "https://cdn.example/media/avatar.png");

        assertEquals(MediaAssetStatus.ACTIVE, asset.getStatus());
        assertEquals(Long.valueOf(1024L), asset.getActualSize());
        assertEquals("etag-1", asset.getEtag());
        assertNotNull(asset.getActivatedAt());
    }

    @Test
    void rejectsMismatchedUploadedMetadata() {
        MediaAsset asset = MediaAsset.create(1L,
                new UploadRequest("avatar.png", "image/png", 1024L, MediaUsage.AVATAR));

        AppException exception = assertThrows(AppException.class,
                () -> asset.activate(new StorageObjectMetadata(2048L, "image/png", "etag-1"), "url"));

        assertEquals(ResponseCode.OBJECT_METADATA_MISMATCH.getCode(), exception.getCode());
        assertEquals(MediaAssetStatus.PENDING, asset.getStatus());
    }
}