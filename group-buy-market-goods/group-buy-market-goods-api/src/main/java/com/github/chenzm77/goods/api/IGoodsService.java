package com.github.chenzm77.goods.api;

import com.github.chenzm77.goods.api.dto.*;

/** Goods RPC 契约。不返回 Response<T>，业务异常通过 AppException 抛出。 */
public interface IGoodsService {

    ProductDetailDTO queryProductDetail(ProductDetailRequestDTO request);

    /** v2.1：搜索索引专用快照（不调用 groupbuy/marketing/inventory） */
    ProductIndexSnapshotDTO queryProductIndexSnapshot(ProductIndexSnapshotRequestDTO request);

    void createSpu(SpuCommandDTO request);

    void updateSpu(SpuCommandDTO request);

    void deleteSpu(IdCommandDTO request);

    void createSku(SkuCommandDTO request);

    void updateSku(SkuCommandDTO request);

    void deleteSku(IdCommandDTO request);

    void createActivity(ActivityCommandDTO request);

    void updateActivity(ActivityCommandDTO request);

    void deleteActivity(IdCommandDTO request);

    void createActivityItem(ActivityItemCommandDTO request);

    void updateActivityItem(ActivityItemCommandDTO request);

    void deleteActivityItem(IdCommandDTO request);
}
