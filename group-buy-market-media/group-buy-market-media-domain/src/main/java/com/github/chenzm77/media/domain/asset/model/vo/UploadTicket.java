package com.github.chenzm77.media.domain.asset.model.vo;

import com.github.chenzm77.media.domain.asset.model.aggregate.MediaAsset;
import lombok.Value;

@Value
public class UploadTicket {
    MediaAsset asset;
    UploadAuthorization authorization;
}