package com.github.chenzm77.media.infrastructure.dao.mapper;

import com.github.chenzm77.media.infrastructure.dao.po.MediaAssetPO;

public interface MediaAssetMapper {
    MediaAssetPO selectById(String assetId);
    void insert(MediaAssetPO po);
    int update(MediaAssetPO po);
}