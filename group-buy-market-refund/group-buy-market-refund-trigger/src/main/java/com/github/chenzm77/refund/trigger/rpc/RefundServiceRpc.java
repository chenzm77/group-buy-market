package com.github.chenzm77.refund.trigger.rpc;

import com.github.chenzm77.refund.api.IRefundService;
import com.github.chenzm77.refund.api.dto.*;
import com.github.chenzm77.refund.app.service.RefundApplicationService;
import com.github.chenzm77.refund.trigger.context.RpcUserContext;
import org.apache.dubbo.config.annotation.DubboService;
import com.github.chenzm77.refund.trigger.Application;

import jakarta.annotation.Resource;

@DubboService(version = Application.SERVICE_VERSION)
public class RefundServiceRpc implements IRefundService {

    @Resource
    private RefundApplicationService refundApplicationService;
    @Resource
    private RpcUserContext rpcUserContext;

    @Override
    public ApplyRefundResponseDTO applyForRefundOrder(ApplyRefundCommandDTO request) {
        Long userId = rpcUserContext.getUserIdRequired();
        return refundApplicationService.applyForRefundOrder(request, userId);
    }

    @Override
    public void approveRefund(ApproveRefundCommandDTO request) {
        refundApplicationService.approveRefund(request, rpcUserContext.getUserIdRequired());
    }

    @Override
    public void rejectRefund(RejectRefundCommandDTO request) {
        refundApplicationService.rejectRefund(request, rpcUserContext.getUserIdRequired());
    }

    @Override
    public void shipRefundGoods(ShipRefundGoodsCommandDTO request) {
        refundApplicationService.shipRefundGoods(request, rpcUserContext.getUserIdRequired());
    }

    @Override
    public void confirmReturnReceived(ConfirmReturnReceivedDTO request) {
        refundApplicationService.confirmReturnReceived(request, rpcUserContext.getUserIdRequired());
    }

    @Override
    public void retryRefund(RetryRefundDTO request) {
        refundApplicationService.retryRefund(request);
    }

    @Override
    public RefundDTO queryAdminRefund(QueryRefundRequestDTO request) {
        return refundApplicationService.queryAdminRefund(request);
    }

    @Override
    public java.util.List<RefundDTO> listRefunds(ListRefundsRequestDTO request) {
        return refundApplicationService.listRefunds(request);
    }

    @Override
    public RefundDTO queryRefund(QueryRefundRequestDTO request) {
        return refundApplicationService.queryRefund(request, rpcUserContext.getUserIdRequired());
    }
}
