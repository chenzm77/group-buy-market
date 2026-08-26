package com.github.chenzm77.media.domain.service.impl;

import com.github.chenzm77.media.domain.acl.ObjectStorageProvider;
import com.github.chenzm77.media.domain.asset.model.aggregate.MediaAsset;
import com.github.chenzm77.media.domain.asset.model.vo.DownloadAuthorization;
import com.github.chenzm77.media.domain.asset.model.vo.MediaAssetStatus;
import com.github.chenzm77.media.domain.asset.model.vo.MediaUsage;
import com.github.chenzm77.media.domain.asset.model.vo.StorageScope;
import com.github.chenzm77.media.domain.asset.model.vo.StorageObjectMetadata;
import com.github.chenzm77.media.domain.asset.model.vo.UploadAuthorization;
import com.github.chenzm77.media.domain.asset.model.vo.UploadRequest;
import com.github.chenzm77.media.domain.asset.model.vo.UploadTicket;
import com.github.chenzm77.media.domain.asset.repository.MediaAssetRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MediaDomainServiceImplTest {

    @Mock private MediaAssetRepository mediaAssetRepository;
    @Mock private ObjectStorageProvider objectStorageProvider;

    private MediaDomainServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new MediaDomainServiceImpl();
        ReflectionTestUtils.setField(service, "mediaAssetRepository", mediaAssetRepository);
        ReflectionTestUtils.setField(service, "objectStorageProvider", objectStorageProvider);
    }

    @Test
    void savesPendingAssetBeforeAuthorizingUpload() {
        when(objectStorageProvider.authorizeUpload(any(), any(), any()))
                .thenReturn(new UploadAuthorization("https://upload.example", 1000L));

        UploadTicket ticket = service.createUpload(1L,
                new UploadRequest("avatar.jpg", "image/jpeg", 100L, MediaUsage.AVATAR));

        InOrder order = inOrder(mediaAssetRepository, objectStorageProvider);
        order.verify(mediaAssetRepository).save(ticket.getAsset());
        order.verify(objectStorageProvider).authorizeUpload(
                StorageScope.PUBLIC, ticket.getAsset().getObjectKey(), ticket.getAsset().getContentType());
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

        MediaAsset confirmed = service.confirmUpload(1L, asset.getAssetId());

        assertEquals(MediaAssetStatus.ACTIVE, confirmed.getStatus());
        verify(mediaAssetRepository).update(asset);
    }

        @Test
        void authorizesDownloadForOwnedActivePrivateAsset() {
                MediaAsset asset = MediaAsset.create(1L,
                                new UploadRequest("evidence.png", "image/png", 100L, MediaUsage.REFUND_EVIDENCE));
                asset.activate(new StorageObjectMetadata(100L, "image/png", "etag"), null);
                when(mediaAssetRepository.findById(asset.getAssetId())).thenReturn(asset);
                when(objectStorageProvider.authorizeDownload(StorageScope.PRIVATE, asset.getObjectKey()))
                                .thenReturn(new DownloadAuthorization("https://private.example/signed", 1000L));

                DownloadAuthorization authorization = service.createDownloadUrl(1L, asset.getAssetId());

                assertEquals("https://private.example/signed", authorization.getDownloadUrl());
                verify(objectStorageProvider).authorizeDownload(StorageScope.PRIVATE, asset.getObjectKey());
        }
}