package com.github.chenzm77.media.app.asset;

import com.github.chenzm77.media.api.dto.CreateUploadCommandDTO;
import com.github.chenzm77.media.api.dto.DownloadUrlDTO;
import com.github.chenzm77.media.api.dto.UploadConfirmationDTO;
import com.github.chenzm77.media.api.dto.UploadTicketDTO;
import com.github.chenzm77.media.domain.asset.model.aggregate.MediaAsset;
import com.github.chenzm77.media.domain.asset.model.vo.DownloadAuthorization;
import com.github.chenzm77.media.domain.asset.model.vo.MediaUsage;
import com.github.chenzm77.media.domain.asset.model.vo.UploadRequest;
import com.github.chenzm77.media.domain.asset.model.vo.UploadTicket;
import com.github.chenzm77.media.domain.service.MediaDomainService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import jakarta.annotation.Resource;

@Service
public class MediaApplicationService {

    @Resource
    private MediaDomainService mediaDomainService;

    @Transactional
    public UploadTicketDTO createUpload(Long ownerId, CreateUploadCommandDTO request) {
        UploadRequest uploadRequest = new UploadRequest(request.getFileName(), request.getContentType(),
                request.getSize() == null ? 0L : request.getSize(), MediaUsage.fromCode(request.getUsage()));
        UploadTicket ticket = mediaDomainService.createUpload(ownerId, uploadRequest);
        return UploadTicketDTO.builder()
                .assetId(ticket.getAsset().getAssetId())
                .uploadUrl(ticket.getAuthorization().getUploadUrl())
                .expiresAt(ticket.getAuthorization().getExpiresAt())
                .build();
    }

    @Transactional
    public UploadConfirmationDTO confirmUpload(Long ownerId, String assetId) {
        MediaAsset asset = mediaDomainService.confirmUpload(ownerId, assetId);
        return UploadConfirmationDTO.builder()
                .assetId(asset.getAssetId())
                .publicUrl(asset.getPublicUrl())
                .build();
    }

    public DownloadUrlDTO createDownloadUrl(Long ownerId, String assetId) {
        DownloadAuthorization authorization = mediaDomainService.createDownloadUrl(ownerId, assetId);
        return DownloadUrlDTO.builder()
                .assetId(assetId)
                .downloadUrl(authorization.getDownloadUrl())
                .expiresAt(authorization.getExpiresAt())
                .build();
    }

    @Transactional
    public void deleteAsset(Long ownerId, String assetId) {
        mediaDomainService.deleteAsset(ownerId, assetId);
    }
}