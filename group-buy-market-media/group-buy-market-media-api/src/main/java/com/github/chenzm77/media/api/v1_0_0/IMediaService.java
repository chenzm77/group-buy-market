package com.github.chenzm77.media.api.v1_0_0;

import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.common.gateway.GatewayApi;
import com.github.chenzm77.common.gateway.GatewayAccess;
import com.github.chenzm77.common.gateway.GatewayHttpMethod;

import com.github.chenzm77.media.api.v1_0_0.dto.ConfirmUploadCommandDTO;
import com.github.chenzm77.media.api.v1_0_0.dto.CreateDownloadUrlRequestDTO;
import com.github.chenzm77.media.api.v1_0_0.dto.CreateUploadCommandDTO;
import com.github.chenzm77.media.api.v1_0_0.dto.DeleteMediaAssetCommandDTO;
import com.github.chenzm77.media.api.v1_0_0.dto.DownloadUrlDTO;
import com.github.chenzm77.media.api.v1_0_0.dto.UploadConfirmationDTO;
import com.github.chenzm77.media.api.v1_0_0.dto.UploadTicketDTO;

public interface IMediaService {

    String VERSION = "1.0.0";

    /**
     * 申请文件上传。Media 校验文件元数据、按 usage 选择公共或私有 Bucket，
        * 创建 PENDING 资产并返回 assetId、短期 PUT 预签名 URL 及过期时间。
     */
    @GatewayApi(path = "/api/media/uploads/create", method = GatewayHttpMethod.POST, access = GatewayAccess.LOGIN)
    UploadTicketDTO createUpload(CreateUploadCommandDTO request) throws AppException;

    /**
     * 确认文件已上传。前端 PUT OSS 成功后调用，Media 从对应 Bucket 读取并核对
        * 实际元数据并激活资产；成功返回即代表确认完成，仅公共资源返回稳定 publicUrl。
     */
    @GatewayApi(path = "/api/media/uploads/confirm", method = GatewayHttpMethod.POST, access = GatewayAccess.LOGIN)
    UploadConfirmationDTO confirmUpload(ConfirmUploadCommandDTO request) throws AppException;

    /**
     * 为当前用户拥有的 ACTIVE 私有资产签发短期 GET 预签名 URL。
     * 公共资源、未激活资源或不属于当前用户的资产会被拒绝。
     */
    @GatewayApi(path = "/api/media/download-url", method = GatewayHttpMethod.POST, access = GatewayAccess.LOGIN)
    DownloadUrlDTO createDownloadUrl(CreateDownloadUrlRequestDTO request) throws AppException;

    /**
     * 删除当前用户拥有的媒体资产，从对应 Bucket 删除 OSS 对象，并将资产记录软删除。
     */
    @GatewayApi(path = "/api/media/assets/delete", method = GatewayHttpMethod.DELETE, access = GatewayAccess.LOGIN)
    void deleteAsset(DeleteMediaAssetCommandDTO request) throws AppException;
}
