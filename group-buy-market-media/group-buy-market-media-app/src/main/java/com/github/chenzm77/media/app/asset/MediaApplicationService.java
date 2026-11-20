package com.github.chenzm77.media.app.asset;

import com.github.chenzm77.media.api.v1_0_0.dto.ConfirmUploadCommandDTO;
import com.github.chenzm77.media.api.v1_0_0.dto.CreateDownloadUrlRequestDTO;
import com.github.chenzm77.media.api.v1_0_0.dto.CreateUploadCommandDTO;
import com.github.chenzm77.media.api.v1_0_0.dto.DeleteMediaAssetCommandDTO;
import com.github.chenzm77.media.api.v1_0_0.dto.DownloadUrlDTO;
import com.github.chenzm77.media.api.v1_0_0.dto.UploadConfirmationDTO;
import com.github.chenzm77.media.api.v1_0_0.dto.UploadTicketDTO;
import com.github.chenzm77.media.domain.asset.model.aggregate.MediaAsset;
import com.github.chenzm77.media.domain.asset.model.vo.DownloadAuthorization;
import com.github.chenzm77.media.domain.asset.model.vo.MediaUsage;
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
    public UploadConfirmationDTO confirmUpload(Long ownerId, ConfirmUploadCommandDTO request) {
        String assetId = request.getAssetId();
        MediaAsset asset = mediaDomainService.confirmUpload(ownerId, assetId);
        return UploadConfirmationDTO.builder()
                .assetId(asset.getAssetId())
                .publicUrl(asset.getPublicUrl())
                .build();
    }

    public DownloadUrlDTO createDownloadUrl(Long ownerId, CreateDownloadUrlRequestDTO request) {
        String assetId = request.getAssetId();
        DownloadAuthorization authorization = mediaDomainService.createDownloadUrl(ownerId, assetId);
        return DownloadUrlDTO.builder()
                .assetId(assetId)
                .downloadUrl(authorization.getDownloadUrl())
                .expiresAt(authorization.getExpiresAt())
                .build();
    }

    @Transactional
    public void deleteAsset(Long ownerId, DeleteMediaAssetCommandDTO request) {
        String assetId = request.getAssetId();
        mediaDomainService.deleteAsset(ownerId, assetId);
    }
}