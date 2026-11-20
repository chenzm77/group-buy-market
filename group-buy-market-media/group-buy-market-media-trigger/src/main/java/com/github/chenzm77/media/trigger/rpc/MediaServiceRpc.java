package com.github.chenzm77.media.trigger.rpc;

import com.github.chenzm77.media.api.v1_0_0.IMediaService;
import com.github.chenzm77.media.api.v1_0_0.dto.ConfirmUploadCommandDTO;
import com.github.chenzm77.media.api.v1_0_0.dto.CreateDownloadUrlRequestDTO;
import com.github.chenzm77.media.api.v1_0_0.dto.CreateUploadCommandDTO;
import com.github.chenzm77.media.api.v1_0_0.dto.DeleteMediaAssetCommandDTO;
import com.github.chenzm77.media.api.v1_0_0.dto.DownloadUrlDTO;
import com.github.chenzm77.media.api.v1_0_0.dto.UploadConfirmationDTO;
import com.github.chenzm77.media.api.v1_0_0.dto.UploadTicketDTO;
import com.github.chenzm77.media.app.asset.MediaApplicationService;
import com.github.chenzm77.media.trigger.context.RpcMediaContext;
import jakarta.annotation.Resource;
import org.apache.dubbo.config.annotation.DubboService;
import com.github.chenzm77.media.trigger.Application;

@DubboService(version = Application.SERVICE_VERSION)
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
        return mediaApplicationService.confirmUpload(rpcMediaContext.getUserIdRequired(), request);
    }

    @Override
    public DownloadUrlDTO createDownloadUrl(CreateDownloadUrlRequestDTO request) {
        return mediaApplicationService.createDownloadUrl(
                rpcMediaContext.getUserIdRequired(), request);
    }

    @Override
    public void deleteAsset(DeleteMediaAssetCommandDTO request) {
        mediaApplicationService.deleteAsset(rpcMediaContext.getUserIdRequired(), request);
    }
}