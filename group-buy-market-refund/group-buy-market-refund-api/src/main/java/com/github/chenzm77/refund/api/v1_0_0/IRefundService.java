package com.github.chenzm77.refund.api.v1_0_0;

import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.common.gateway.GatewayApi;
import com.github.chenzm77.common.gateway.GatewayAccess;
import com.github.chenzm77.common.gateway.GatewayHttpMethod;

import com.github.chenzm77.refund.api.v1_0_0.dto.*;

/** Refund RPC 契约。不返回 Response<T>，业务异常通过 AppException 抛出。 */
public interface IRefundService {

    String VERSION = "1.0.0";
    @GatewayApi(path = "/api/refunds/apply", method = GatewayHttpMethod.POST, access = GatewayAccess.LOGIN)
    ApplyRefundResponseDTO applyForRefundOrder(ApplyRefundCommandDTO request) throws AppException;
    @GatewayApi(path = "/api/admin/refunds/approve", method = GatewayHttpMethod.POST, access = GatewayAccess.ADMIN)
    void approveRefund(ApproveRefundCommandDTO request) throws AppException;
    @GatewayApi(path = "/api/admin/refunds/reject", method = GatewayHttpMethod.POST, access = GatewayAccess.ADMIN)
    void rejectRefund(RejectRefundCommandDTO request) throws AppException;
    /** 用户退货发货 */
    @GatewayApi(path = "/api/refunds/ship", method = GatewayHttpMethod.POST, access = GatewayAccess.LOGIN)
    void shipRefundGoods(ShipRefundGoodsCommandDTO request) throws AppException;
    /** 管理员确认收到退货并触发资金退款 */
    @GatewayApi(path = "/api/admin/refunds/execute", method = GatewayHttpMethod.POST, access = GatewayAccess.ADMIN)
    void executeRefund(ExecuteRefundCommandDTO request) throws AppException;
    @GatewayApi(path = "/api/refunds/detail", method = GatewayHttpMethod.GET, access = GatewayAccess.LOGIN)
    RefundDTO queryRefund(QueryRefundRequestDTO request) throws AppException;
}
