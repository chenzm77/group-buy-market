package com.github.chenzm77.refund.app.service;

import com.github.chenzm77.order.api.IOrderService;
import com.github.chenzm77.order.api.dto.QueryOrderRequestDTO;
import com.github.chenzm77.payment.api.IPaymentService;
import com.github.chenzm77.payment.api.dto.RefundPaymentCommandDTO;
import com.github.chenzm77.refund.api.dto.*;
import com.github.chenzm77.refund.domain.refund.model.aggregate.RefundOrder;
import com.github.chenzm77.refund.domain.service.RefundDomainService;
import org.apache.dubbo.config.annotation.DubboReference;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;

@Service
public class RefundApplicationService {

    @Resource
    private RefundDomainService refundDomainService;
    @DubboReference(version = "1.0.0", check = false)
    private IOrderService orderService;
    @DubboReference(version = "1.0.0", check = false)
    private IPaymentService paymentService;

    @Transactional
    public ApplyRefundResponseDTO applyForRefundOrder(ApplyRefundCommandDTO request, Long userId) {
        RefundOrder refundOrder = refundDomainService.apply(request.getOrderId(), userId, request.getReason());
        return ApplyRefundResponseDTO.builder()
                .refundId(refundOrder.getId()).refundNo(refundOrder.getRefundNo())
                .status(refundOrder.getStatus()).build();
    }

    @Transactional
    public void approveRefund(ApproveRefundCommandDTO request) {
        RefundOrder refundOrder = refundDomainService.approve(request.getRefundId(), request.getApproveUserId());
        executeRefund(ExecuteRefundCommandDTO.builder().refundId(refundOrder.getId()).build());
    }

    @Transactional
    public void rejectRefund(RejectRefundCommandDTO request) {
        refundDomainService.reject(request.getRefundId(), request.getRejectReason());
    }

    @Transactional
    public void executeRefund(ExecuteRefundCommandDTO request) {
        RefundOrder refundOrder = refundDomainService.execute(request.getRefundId());
        com.github.chenzm77.order.api.dto.OrderDTO order = orderService.queryOrder(
                QueryOrderRequestDTO.builder().orderId(refundOrder.getOrderId()).build());

        // 调用支付服务退款
        paymentService.refundPayment(RefundPaymentCommandDTO.builder()
                .refundNo(refundOrder.getRefundNo()).orderId(order.getOrderId())
                .refundReason(refundOrder.getReason()).build());

        refundDomainService.success(refundOrder.getId());
    }

    public RefundDTO queryRefund(QueryRefundRequestDTO request) {
        RefundOrder refundOrder = refundDomainService.get(request.getRefundId(), request.getRefundNo());
        return RefundDTO.builder()
                .id(refundOrder.getId()).refundNo(refundOrder.getRefundNo())
                .orderId(refundOrder.getOrderId()).userId(refundOrder.getUserId())
                .reason(refundOrder.getReason()).status(refundOrder.getStatus())
                .approveUserId(refundOrder.getApproveUserId()).approveTime(refundOrder.getApproveTime())
                .rejectReason(refundOrder.getRejectReason()).failReason(refundOrder.getFailReason())
                .createTime(refundOrder.getCreateTime()).updateTime(refundOrder.getUpdateTime()).build();
    }
}
