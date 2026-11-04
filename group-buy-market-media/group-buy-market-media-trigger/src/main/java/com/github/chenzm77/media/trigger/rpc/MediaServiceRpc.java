package com.github.chenzm77.media.trigger.rpc;

import com.github.chenzm77.media.api.IMediaService;
import com.github.chenzm77.media.api.dto.ConfirmUploadCommandDTO;
import com.github.chenzm77.media.api.dto.CreateDownloadUrlRequestDTO;
import com.github.chenzm77.media.api.dto.CreateUploadCommandDTO;
import com.github.chenzm77.media.api.dto.DeleteMediaAssetCommandDTO;
import com.github.chenzm77.media.api.dto.DownloadUrlDTO;
import com.github.chenzm77.media.api.dto.UploadConfirmationDTO;
import com.github.chenzm77.media.api.dto.UploadTicketDTO;
import com.github.chenzm77.media.app.asset.MediaApplicationService;
import com.github.chenzm77.media.trigger.context.RpcMediaContext;
import jakarta.annotation.Resource;
import org.apache.dubbo.config.annotation.DubboService;

@DubboService(version = "1.0.0")
public class MediaServiceRpc implements IMediaService {

    @Resource
    private MediaApplicationService mediaApplicationService;
    @Resource
    private RpcMediaContext rpcMediaContext;

    @Override
    public UploadTicketDTO createUpload(CreateUploadCommandDTO request) {
        return MediaRpcAssembler.toUploadTicketDTO(
                mediaApplicationService.createUpload(
                        rpcMediaContext.getUserIdRequired(),
                        MediaRpcAssembler.toUploadRequest(request)));
    }

    @Override
    public UploadConfirmationDTO confirmUpload(ConfirmUploadCommandDTO request) {
        return MediaRpcAssembler.toUploadConfirmationDTO(
                mediaApplicationService.confirmUpload(rpcMediaContext.getUserIdRequired(), request.getAssetId()));
    }

    @Override
    public DownloadUrlDTO createDownloadUrl(CreateDownloadUrlRequestDTO request) {
        return MediaRpcAssembler.toDownloadUrlDTO(
                mediaApplicationService.createDownloadUrl(rpcMediaContext.getUserIdRequired(), request.getAssetId()),
                request.getAssetId());
    }

    @Override
    public void deleteAsset(DeleteMediaAssetCommandDTO request) {
        mediaApplicationService.deleteAsset(rpcMediaContext.getUserIdRequired(), request.getAssetId());
    }
}
