package com.github.chenzm77.fulfillment.api;

import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.common.gateway.GatewayApi;
import com.github.chenzm77.common.gateway.GatewayAccess;
import com.github.chenzm77.common.gateway.GatewayHttpMethod;

import com.github.chenzm77.fulfillment.api.dto.*;

/** Fulfillment RPC 契约。不返回 Response<T>，业务异常通过 AppException 抛出。 */
public interface IFulfillmentService {

    /** 管理员发货（RPC） */
    @GatewayApi(path = "/api/admin/fulfillments/ship", method = GatewayHttpMethod.POST, access = GatewayAccess.ADMIN)
    void shipFulfillment(ShipFulfillmentCommandDTO request) throws AppException;

    /** 管理员确认到货（RPC） */
    @GatewayApi(path = "/api/admin/fulfillments/arrive", method = GatewayHttpMethod.POST, access = GatewayAccess.ADMIN)
    void arriveFulfillment(ArriveFulfillmentCommandDTO request) throws AppException;

    /** 查询履约单 */
    @GatewayApi(path = "/api/admin/fulfillments/detail", method = GatewayHttpMethod.GET, access = GatewayAccess.ADMIN)
    FulfillmentDTO queryFulfillment(QueryFulfillmentRequestDTO request) throws AppException;

    @GatewayApi(path = "/api/admin/fulfillments/list", method = GatewayHttpMethod.GET, access = GatewayAccess.ADMIN)
    java.util.List<FulfillmentDTO> listFulfillments(ListFulfillmentsRequestDTO request) throws AppException;

    @GatewayApi(path = "/api/fulfillments/detail", method = GatewayHttpMethod.GET, access = GatewayAccess.LOGIN)
    FulfillmentDTO queryMyFulfillment(QueryFulfillmentRequestDTO request) throws AppException;

    @GatewayApi(path = "/api/fulfillments/receive", method = GatewayHttpMethod.POST, access = GatewayAccess.LOGIN)
    void receiveFulfillment(ReceiveFulfillmentCommandDTO request) throws AppException;
}
