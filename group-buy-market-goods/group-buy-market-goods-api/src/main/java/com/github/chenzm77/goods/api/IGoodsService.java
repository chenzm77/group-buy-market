package com.github.chenzm77.goods.api;

import com.github.chenzm77.common.exception.AppException;

import com.github.chenzm77.goods.api.dto.*;

/** Goods RPC 契约。不返回 Response<T>，业务异常通过 AppException 抛出。 */
public interface IGoodsService {

    ProductDetailDTO queryProductDetail(ProductDetailRequestDTO request) throws AppException;

    /** v2.1：搜索索引专用快照（不调用 groupbuy/marketing/inventory） */
    ProductIndexSnapshotDTO queryProductIndexSnapshot(ProductIndexSnapshotRequestDTO request) throws AppException;

    Long createSpu(CreateSpuCommandDTO request) throws AppException;

    void updateSpu(UpdateSpuCommandDTO request) throws AppException;

    void replaceSpuSpecs(ReplaceSpuSpecsCommandDTO request) throws AppException;

    void deleteSpu(IdCommandDTO request) throws AppException;

    Long createSku(CreateSkuCommandDTO request) throws AppException;

    void updateSku(UpdateSkuCommandDTO request) throws AppException;

    void deleteSku(IdCommandDTO request) throws AppException;

    void createActivity(ActivityCommandDTO request) throws AppException;

    void updateActivity(ActivityCommandDTO request) throws AppException;

    void deleteActivity(IdCommandDTO request) throws AppException;

    void createActivityItem(ActivityItemCommandDTO request) throws AppException;

    void updateActivityItem(ActivityItemCommandDTO request) throws AppException;

    void deleteActivityItem(ActivityItemCommandDTO request) throws AppException;
}
