package com.github.chenzm77.goods.api;

import com.github.chenzm77.goods.api.dto.*;

/** Goods RPC 契约。不返回 Response<T>，业务异常通过 AppException 抛出。 */
public interface IGoodsService {

    ProductDetailDTO queryProductDetail(ProductDetailRequestDTO request);

    /** v2.1：搜索索引专用快照（不调用 groupbuy/marketing/inventory） */
    ProductIndexSnapshotDTO queryProductIndexSnapshot(ProductIndexSnapshotRequestDTO request);

    Long createSpu(CreateSpuCommandDTO request);

    void updateSpu(UpdateSpuCommandDTO request);

    void replaceSpuSpecs(ReplaceSpuSpecsCommandDTO request);

    void deleteSpu(IdCommandDTO request);

    Long createSku(CreateSkuCommandDTO request);

    void updateSku(UpdateSkuCommandDTO request);

    void deleteSku(IdCommandDTO request);

    void createActivity(ActivityCommandDTO request);

    void updateActivity(ActivityCommandDTO request);

    void deleteActivity(IdCommandDTO request);

    void createActivityItem(ActivityItemCommandDTO request);

    void updateActivityItem(ActivityItemCommandDTO request);

    void deleteActivityItem(ActivityItemCommandDTO request);
}
