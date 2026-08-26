package com.github.chenzm77.media.domain.service;

import com.github.chenzm77.media.domain.asset.model.aggregate.MediaAsset;
import com.github.chenzm77.media.domain.asset.model.vo.DownloadAuthorization;
import com.github.chenzm77.media.domain.asset.model.vo.UploadRequest;
import com.github.chenzm77.media.domain.asset.model.vo.UploadTicket;

public interface MediaDomainService {

    UploadTicket createUpload(Long ownerId, UploadRequest request);

    MediaAsset confirmUpload(Long ownerId, String assetId);

    DownloadAuthorization createDownloadUrl(Long ownerId, String assetId);

    void deleteAsset(Long ownerId, String assetId);
}