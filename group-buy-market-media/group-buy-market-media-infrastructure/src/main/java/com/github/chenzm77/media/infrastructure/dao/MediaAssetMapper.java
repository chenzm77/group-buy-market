package com.github.chenzm77.media.infrastructure.dao;

import com.github.chenzm77.media.infrastructure.dao.po.MediaAssetPO;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface MediaAssetMapper {
    MediaAssetPO selectById(String assetId);
    void insert(MediaAssetPO po);
    int update(MediaAssetPO po);
}