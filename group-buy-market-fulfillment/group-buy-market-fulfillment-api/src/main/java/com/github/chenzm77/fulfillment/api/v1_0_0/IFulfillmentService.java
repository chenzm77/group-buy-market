package com.github.chenzm77.fulfillment.api.v1_0_0;

import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.common.gateway.GatewayApi;
import com.github.chenzm77.common.gateway.GatewayAccess;
import com.github.chenzm77.common.gateway.GatewayHttpMethod;

import com.github.chenzm77.fulfillment.api.v1_0_0.dto.*;

/** Fulfillment RPC 契约。不返回 Response<T>，业务异常通过 AppException 抛出。 */
public interface IFulfillmentService {

    String VERSION = "1.0.0";

    /** 管理员发货（RPC） */
    @GatewayApi(path = "/api/admin/fulfillments/ship", method = GatewayHttpMethod.POST, access = GatewayAccess.ADMIN)
    void shipFulfillment(ShipFulfillmentCommandDTO request) throws AppException;

    /** 管理员确认到货（RPC） */
    @GatewayApi(path = "/api/admin/fulfillments/arrive", method = GatewayHttpMethod.POST, access = GatewayAccess.ADMIN)
    void arriveFulfillment(ArriveFulfillmentCommandDTO request) throws AppException;

    /** 查询履约单 */
    @GatewayApi(path = "/api/admin/fulfillments/detail", method = GatewayHttpMethod.GET, access = GatewayAccess.ADMIN)
    FulfillmentDTO queryFulfillment(QueryFulfillmentRequestDTO request) throws AppException;

    // === 以下为 v2.0 废弃的 RPC 方法，已改为 MQ Command ===
}
