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
import org.apache.dubbo.config.annotation.DubboService;

import jakarta.annotation.Resource;

@DubboService(version = "1.0.0")
public class MediaServiceRpc implements IMediaService {

    @Resource
    private MediaApplicationService mediaApplicationService;
    @Resource
    private RpcMediaContext rpcMediaContext;

    @Override
    public UploadTicketDTO createUpload(CreateUploadCommandDTO request) {
        return mediaApplicationService.createUpload(rpcMediaContext.getUserIdRequired(), request);
    }

    @Override
    public UploadConfirmationDTO confirmUpload(ConfirmUploadCommandDTO request) {
        return mediaApplicationService.confirmUpload(rpcMediaContext.getUserIdRequired(), request.getAssetId());
    }

    @Override
    public DownloadUrlDTO createDownloadUrl(CreateDownloadUrlRequestDTO request) {
        return mediaApplicationService.createDownloadUrl(
                rpcMediaContext.getUserIdRequired(), request.getAssetId());
    }

    @Override
    public void deleteAsset(DeleteMediaAssetCommandDTO request) {
        mediaApplicationService.deleteAsset(rpcMediaContext.getUserIdRequired(), request.getAssetId());
    }
}