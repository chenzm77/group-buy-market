package com.github.chenzm77.media.app.asset;

import com.github.chenzm77.common.exception.AppException;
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
import com.github.chenzm77.media.domain.asset.model.vo.StorageScope;
import com.github.chenzm77.media.domain.asset.model.vo.StorageObjectMetadata;
import com.github.chenzm77.media.domain.asset.model.vo.UploadRequest;
import com.github.chenzm77.media.domain.asset.repository.MediaAssetRepository;
import com.github.chenzm77.media.domain.service.impl.MediaDomainServiceImpl;
import com.github.chenzm77.media.types.enums.ResponseCode;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MediaApplicationServiceTest {

    @Mock private MediaAssetRepository mediaAssetRepository;
    @Mock private ObjectStorageProvider objectStorageProvider;

    private MediaApplicationService service;

    @BeforeEach
    void setUp() {
        service = new MediaApplicationService(new MediaDomainServiceImpl(mediaAssetRepository), objectStorageProvider);
    }

    @Test
    void savesPendingAssetBeforeAuthorizingUpload() {
        Map<String, String> requiredHeaders = Map.of("Content-Type", "image/jpeg", "x-oss-forbid-overwrite", "true");
        when(objectStorageProvider.authorizeUpload(any(), any(), any()))
                .thenReturn(new SignedUrl("https://upload.example", 1000L, requiredHeaders));

        UploadTicketDTO ticket = service.createUpload(1L, CreateUploadCommandDTO.builder()
                .fileName("avatar.jpg").contentType("image/jpeg").size(100L).usage("AVATAR").build());

        var saved = ArgumentCaptor.forClass(MediaAsset.class);
        InOrder order = inOrder(mediaAssetRepository, objectStorageProvider);
        order.verify(mediaAssetRepository).save(saved.capture());
        MediaAsset asset = saved.getValue();
        order.verify(objectStorageProvider).authorizeUpload(
                StorageScope.PUBLIC, asset.getObjectKey(), asset.getContentType());
        assertEquals(MediaAssetStatus.PENDING, asset.getStatus());
        assertEquals(asset.getAssetId(), ticket.getAssetId());
        assertEquals("https://upload.example", ticket.getUploadUrl());
        assertEquals(requiredHeaders, ticket.getRequiredHeaders());
    }

    @Test
    void confirmsUploadedObjectAndPersistsActiveAsset() {
        MediaAsset asset = MediaAsset.create(1L,
                new UploadRequest("avatar.jpg", "image/jpeg", 100L, MediaUsage.AVATAR));
        when(mediaAssetRepository.findById(asset.getAssetId())).thenReturn(asset);
        when(objectStorageProvider.inspect(StorageScope.PUBLIC, asset.getObjectKey()))
                .thenReturn(new StorageObjectMetadata(100L, "image/jpeg", "etag"));
        when(objectStorageProvider.publicUrl(StorageScope.PUBLIC, asset.getObjectKey()))
                .thenReturn("https://cdn.example/asset.jpg");

        UploadConfirmationDTO confirmed = service.confirmUpload(1L, new ConfirmUploadCommandDTO(asset.getAssetId()));

        assertEquals(MediaAssetStatus.ACTIVE, asset.getStatus());
        assertEquals("https://cdn.example/asset.jpg", confirmed.getPublicUrl());
        verify(mediaAssetRepository).update(asset);
    }

    @Test
    void authorizesDownloadForOwnedActivePrivateAsset() {
        MediaAsset asset = MediaAsset.create(1L,
                new UploadRequest("evidence.png", "image/png", 100L, MediaUsage.REFUND_EVIDENCE));
        asset.activate(new StorageObjectMetadata(100L, "image/png", "etag"), null);
        when(mediaAssetRepository.findById(asset.getAssetId())).thenReturn(asset);
        when(objectStorageProvider.authorizeDownload(StorageScope.PRIVATE, asset.getObjectKey()))
                .thenReturn(new SignedUrl("https://private.example/signed", 1000L, Map.of()));

        DownloadUrlDTO authorization = service.createDownloadUrl(1L, new CreateDownloadUrlRequestDTO(asset.getAssetId()));

        assertEquals("https://private.example/signed", authorization.getDownloadUrl());
        verify(objectStorageProvider).authorizeDownload(StorageScope.PRIVATE, asset.getObjectKey());
    }

    @Test
    void checksOwnershipBeforeSigningADownload() {
        MediaAsset asset = MediaAsset.create(1L,
                new UploadRequest("evidence.png", "image/png", 100L, MediaUsage.REFUND_EVIDENCE));
        asset.activate(new StorageObjectMetadata(100L, "image/png", "etag"), null);
        when(mediaAssetRepository.findById(asset.getAssetId())).thenReturn(asset);

        AppException failure = assertThrows(AppException.class,
                () -> service.createDownloadUrl(2L, new CreateDownloadUrlRequestDTO(asset.getAssetId())));

        assertEquals(ResponseCode.ASSET_ACCESS_DENIED.getCode(), failure.getCode());
        verifyNoInteractions(objectStorageProvider);
    }

    @Test
    void deletesObjectBeforePersistingDeletedState() {
        MediaAsset asset = MediaAsset.create(1L,
                new UploadRequest("avatar.jpg", "image/jpeg", 100L, MediaUsage.AVATAR));
        when(mediaAssetRepository.findById(asset.getAssetId())).thenReturn(asset);

        service.deleteAsset(1L, new DeleteMediaAssetCommandDTO(asset.getAssetId()));

        InOrder order = inOrder(objectStorageProvider, mediaAssetRepository);
        order.verify(objectStorageProvider).delete(StorageScope.PUBLIC, asset.getObjectKey());
        order.verify(mediaAssetRepository).update(asset);
        assertEquals(MediaAssetStatus.DELETED, asset.getStatus());
    }
}
