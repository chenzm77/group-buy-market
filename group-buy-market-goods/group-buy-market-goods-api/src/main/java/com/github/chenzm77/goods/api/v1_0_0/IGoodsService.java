package com.github.chenzm77.goods.api.v1_0_0;

import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.common.gateway.GatewayApi;
import com.github.chenzm77.common.gateway.GatewayAccess;
import com.github.chenzm77.common.gateway.GatewayHttpMethod;

import com.github.chenzm77.goods.api.v1_0_0.dto.*;

/** Goods RPC 契约。不返回 Response<T>，业务异常通过 AppException 抛出。 */
public interface IGoodsService {

    String VERSION = "1.0.0";

    @GatewayApi(path = "/api/goods/detail", method = GatewayHttpMethod.GET, access = GatewayAccess.OPTIONAL_LOGIN)
    ProductDetailDTO queryProductDetail(ProductDetailRequestDTO request) throws AppException;

    /** v2.1：搜索索引专用快照（不调用 groupbuy/marketing/inventory） */
    ProductIndexSnapshotDTO queryProductIndexSnapshot(ProductIndexSnapshotRequestDTO request) throws AppException;

    @GatewayApi(path = "/api/admin/goods/spus/create", method = GatewayHttpMethod.POST, access = GatewayAccess.ADMIN)
    Long createSpu(CreateSpuCommandDTO request) throws AppException;

    @GatewayApi(path = "/api/admin/goods/spus/update", method = GatewayHttpMethod.PUT, access = GatewayAccess.ADMIN)
    void updateSpu(UpdateSpuCommandDTO request) throws AppException;

    @GatewayApi(path = "/api/admin/goods/spus/specs", method = GatewayHttpMethod.PUT, access = GatewayAccess.ADMIN)
    void replaceSpuSpecs(ReplaceSpuSpecsCommandDTO request) throws AppException;

    @GatewayApi(path = "/api/admin/goods/spus/delete", method = GatewayHttpMethod.DELETE, access = GatewayAccess.ADMIN)
    void deleteSpu(IdCommandDTO request) throws AppException;

    @GatewayApi(path = "/api/admin/goods/skus/create", method = GatewayHttpMethod.POST, access = GatewayAccess.ADMIN)
    Long createSku(CreateSkuCommandDTO request) throws AppException;

    @GatewayApi(path = "/api/admin/goods/skus/update", method = GatewayHttpMethod.PUT, access = GatewayAccess.ADMIN)
    void updateSku(UpdateSkuCommandDTO request) throws AppException;

    @GatewayApi(path = "/api/admin/goods/skus/delete", method = GatewayHttpMethod.DELETE, access = GatewayAccess.ADMIN)
    void deleteSku(IdCommandDTO request) throws AppException;

    @GatewayApi(path = "/api/admin/goods/activities/create", method = GatewayHttpMethod.POST, access = GatewayAccess.ADMIN)
    void createActivity(ActivityCommandDTO request) throws AppException;

    @GatewayApi(path = "/api/admin/goods/activities/update", method = GatewayHttpMethod.PUT, access = GatewayAccess.ADMIN)
    void updateActivity(ActivityCommandDTO request) throws AppException;

    @GatewayApi(path = "/api/admin/goods/activities/delete", method = GatewayHttpMethod.DELETE, access = GatewayAccess.ADMIN)
    void deleteActivity(IdCommandDTO request) throws AppException;

    @GatewayApi(path = "/api/admin/goods/activity-items/create", method = GatewayHttpMethod.POST, access = GatewayAccess.ADMIN)
    void createActivityItem(ActivityItemCommandDTO request) throws AppException;

    @GatewayApi(path = "/api/admin/goods/activity-items/update", method = GatewayHttpMethod.PUT, access = GatewayAccess.ADMIN)
    void updateActivityItem(ActivityItemCommandDTO request) throws AppException;

    @GatewayApi(path = "/api/admin/goods/activity-items/delete", method = GatewayHttpMethod.DELETE, access = GatewayAccess.ADMIN)
    void deleteActivityItem(ActivityItemCommandDTO request) throws AppException;
}
