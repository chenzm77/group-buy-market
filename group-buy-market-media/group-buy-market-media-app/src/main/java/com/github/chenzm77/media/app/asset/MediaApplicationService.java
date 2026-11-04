package com.github.chenzm77.media.app.asset;

import com.github.chenzm77.media.domain.asset.model.aggregate.MediaAsset;
import com.github.chenzm77.media.domain.asset.model.vo.DownloadAuthorization;
import com.github.chenzm77.media.domain.asset.model.vo.UploadRequest;
import com.github.chenzm77.media.domain.asset.model.vo.UploadTicket;
import com.github.chenzm77.media.domain.service.MediaDomainService;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MediaApplicationService {

    @Resource
    private MediaDomainService mediaDomainService;

    @Transactional
    public UploadTicket createUpload(Long ownerId, UploadRequest uploadRequest) {
        UploadTicket ticket = mediaDomainService.createUpload(ownerId, uploadRequest);
        return ticket;
    }

    @Transactional
    public MediaAsset confirmUpload(Long ownerId, String assetId) {
        MediaAsset asset = mediaDomainService.confirmUpload(ownerId, assetId);
        return asset;
    }

    public DownloadAuthorization createDownloadUrl(Long ownerId, String assetId) {
        DownloadAuthorization authorization = mediaDomainService.createDownloadUrl(ownerId, assetId);
        return authorization;
    }

    @Transactional
    public void deleteAsset(Long ownerId, String assetId) {
        mediaDomainService.deleteAsset(ownerId, assetId);
    }
}
