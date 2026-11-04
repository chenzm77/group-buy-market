package com.github.chenzm77.refund.trigger.rpc;

import com.github.chenzm77.refund.api.IRefundService;
import com.github.chenzm77.refund.api.dto.*;
import com.github.chenzm77.refund.app.service.RefundApplicationService;
import com.github.chenzm77.refund.trigger.context.RpcUserContext;
import jakarta.annotation.Resource;
import org.apache.dubbo.config.annotation.DubboService;

@DubboService(version = "1.0.0")
public class RefundServiceRpc implements IRefundService {

    @Resource
    private RefundApplicationService refundApplicationService;
    @Resource
    private RpcUserContext rpcUserContext;

    @Override
    public ApplyRefundResponseDTO applyForRefundOrder(ApplyRefundCommandDTO request) {
        Long userId = rpcUserContext.getUserIdRequired();
        return RefundRpcAssembler.toApplyResponse(
                refundApplicationService.applyForRefundOrder(request.getOrderId(), request.getReason(), userId));
    }

    @Override
    public void approveRefund(ApproveRefundCommandDTO request) {
        request.setApproveUserId(rpcUserContext.getUserIdRequired());
        refundApplicationService.approveRefund(request.getRefundId(), request.getApproveUserId());
    }

    @Override
    public void rejectRefund(RejectRefundCommandDTO request) {
        refundApplicationService.rejectRefund(request.getRefundId(), request.getRejectReason());
    }

    @Override
    public void shipRefundGoods(ShipRefundGoodsCommandDTO request) {
        refundApplicationService.shipRefundGoods(
                request.getRefundId(),
                request.getRefundNo(),
                request.getReturnLogisticsCompany(),
                request.getReturnLogisticsNo(),
                rpcUserContext.getUserIdRequired());
    }

    @Override
    public void executeRefund(ExecuteRefundCommandDTO request) {
        refundApplicationService.executeRefund(request.getRefundId());
    }

    @Override
    public RefundDTO queryRefund(QueryRefundRequestDTO request) {
        return RefundRpcAssembler.toResponse(
                refundApplicationService.queryRefund(
                        request.getRefundId(),
                        request.getRefundNo(),
                        rpcUserContext.getUserIdRequired()));
    }
}
