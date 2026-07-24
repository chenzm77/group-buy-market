package com.github.chenzm77.refund.app.service;

import com.github.chenzm77.groupbuy.api.IGroupBuyService;
import com.github.chenzm77.groupbuy.api.dto.RefundGroupMemberCommandDTO;
import com.github.chenzm77.inventory.api.IInventoryService;
import com.github.chenzm77.inventory.api.dto.RefundInventoryCommandDTO;
import com.github.chenzm77.order.api.IOrderService;
import com.github.chenzm77.order.api.dto.IdCommandDTO;
import com.github.chenzm77.order.api.dto.QueryOrderRequestDTO;
import com.github.chenzm77.payment.api.IPaymentService;
import com.github.chenzm77.payment.api.dto.RefundPaymentCommandDTO;
import com.github.chenzm77.refund.api.dto.*;
import com.github.chenzm77.refund.domain.refund.model.aggregate.RefundOrder;
import com.github.chenzm77.refund.domain.service.RefundDomainService;
import com.github.chenzm77.fulfillment.api.IFulfillmentService;
import com.github.chenzm77.fulfillment.api.dto.RefundFulfillmentCommandDTO;
import org.apache.dubbo.config.annotation.DubboReference;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;

@Service
public class RefundApplicationService {

    @Resource
    private RefundDomainService refundDomainService;
    @DubboReference(version = "1.0.0")
    private IOrderService orderService;
    @DubboReference(version = "1.0.0")
    private IPaymentService paymentService;
    @DubboReference(version = "1.0.0")
    private IInventoryService inventoryService;
    @DubboReference(version = "1.0.0")
    private IGroupBuyService groupBuyService;
    @DubboReference(version = "1.0.0")
    private IFulfillmentService fulfillmentService;

    @Transactional
    public ApplyRefundResponseDTO applyForRefundOrder(ApplyRefundCommandDTO request) {
        RefundOrder refundOrder = refundDomainService.apply(request.getOrderId(), request.getUserId(), request.getReason());
        orderService.markRefundApplying(IdCommandDTO.builder().id(request.getOrderId()).build());
        return ApplyRefundResponseDTO.builder().refundId(refundOrder.getId()).refundNo(refundOrder.getRefundNo()).status(refundOrder.getStatus()).build();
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
        var orderResp = orderService.queryOrder(QueryOrderRequestDTO.builder().orderId(refundOrder.getOrderId()).build());
        var order = orderResp.getData();
        orderService.markRefunding(IdCommandDTO.builder().id(order.getOrderId()).build());
        inventoryService.refundInventory(RefundInventoryCommandDTO.builder().refundId(refundOrder.getId()).orderId(order.getOrderId()).skuId(order.getSkuId()).activityId(order.getActivityId()).quantity(order.getQuantity()).build());
        if (order.getTeamMemberId() != null) {
            groupBuyService.refundMember(RefundGroupMemberCommandDTO.builder().teamMemberId(order.getTeamMemberId()).refundId(refundOrder.getId()).build());
        }
        fulfillmentService.refundFulfillment(RefundFulfillmentCommandDTO.builder().orderId(order.getOrderId()).build());
        paymentService.refundPayment(RefundPaymentCommandDTO.builder().refundNo(refundOrder.getRefundNo()).orderId(order.getOrderId()).refundReason(refundOrder.getReason()).build());
        orderService.markRefunded(IdCommandDTO.builder().id(order.getOrderId()).build());
        refundDomainService.success(refundOrder.getId());
    }

    public RefundDTO queryRefund(QueryRefundRequestDTO request) {
        RefundOrder refundOrder = refundDomainService.get(request.getRefundId(), request.getRefundNo());
        return RefundDTO.builder().id(refundOrder.getId()).refundNo(refundOrder.getRefundNo()).orderId(refundOrder.getOrderId()).userId(refundOrder.getUserId())
                .reason(refundOrder.getReason()).status(refundOrder.getStatus()).approveUserId(refundOrder.getApproveUserId()).approveTime(refundOrder.getApproveTime())
                .rejectReason(refundOrder.getRejectReason()).failReason(refundOrder.getFailReason()).createTime(refundOrder.getCreateTime()).updateTime(refundOrder.getUpdateTime()).build();
    }
}
