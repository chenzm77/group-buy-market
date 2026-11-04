package com.github.chenzm77.media.trigger.rpc;

import com.github.chenzm77.media.api.dto.CreateUploadCommandDTO;
import com.github.chenzm77.media.api.dto.DownloadUrlDTO;
import com.github.chenzm77.media.api.dto.UploadConfirmationDTO;
import com.github.chenzm77.media.api.dto.UploadTicketDTO;
import com.github.chenzm77.media.domain.asset.model.aggregate.MediaAsset;
import com.github.chenzm77.media.domain.asset.model.vo.DownloadAuthorization;
import com.github.chenzm77.media.domain.asset.model.vo.MediaUsage;
import com.github.chenzm77.media.domain.asset.model.vo.UploadRequest;
import com.github.chenzm77.media.domain.asset.model.vo.UploadTicket;

/** RPC 契约与内部模型的显式适配；只转换数据，不承接事务或业务规则。 */
final class MediaRpcAssembler {

    private MediaRpcAssembler() {
    }

    static UploadTicketDTO toUploadTicketDTO(UploadTicket ticket) {
        return UploadTicketDTO.builder()
                .assetId(ticket.getAsset().getAssetId())
                .uploadUrl(ticket.getAuthorization().getUploadUrl())
                .expiresAt(ticket.getAuthorization().getExpiresAt())
                .build();
    }

    static UploadConfirmationDTO toUploadConfirmationDTO(MediaAsset asset) {
        return UploadConfirmationDTO.builder()
                .assetId(asset.getAssetId())
                .publicUrl(asset.getPublicUrl())
                .build();
    }

    static DownloadUrlDTO toDownloadUrlDTO(DownloadAuthorization authorization, String assetId) {
        return DownloadUrlDTO.builder()
                .assetId(assetId)
                .downloadUrl(authorization.getDownloadUrl())
                .expiresAt(authorization.getExpiresAt())
                .build();
    }

    static UploadRequest toUploadRequest(CreateUploadCommandDTO request) {
        return new UploadRequest(request.getFileName(), request.getContentType(),
                request.getSize() == null ? 0L : request.getSize(), MediaUsage.fromCode(request.getUsage()));
    }
}

