package com.github.chenzm77.media.domain.asset.repository;

import com.github.chenzm77.media.domain.asset.model.aggregate.MediaAsset;

public interface MediaAssetRepository {

    MediaAsset findById(String assetId);

    void save(MediaAsset asset);

    void update(MediaAsset asset);
}