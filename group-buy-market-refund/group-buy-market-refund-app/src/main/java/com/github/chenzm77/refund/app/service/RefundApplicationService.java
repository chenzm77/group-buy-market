package com.github.chenzm77.refund.app.service;

import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.refund.api.dto.*;
import com.github.chenzm77.refund.app.acl.OrderProvider;
import com.github.chenzm77.refund.domain.refund.model.aggregate.RefundOrder;
import com.github.chenzm77.refund.domain.refund.model.valueobject.RefundType;
import com.github.chenzm77.refund.domain.refund.repository.RefundOrderRepository;
import com.github.chenzm77.refund.types.enums.ResponseCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static com.github.chenzm77.refund.domain.refund.model.valueobject.RefundType.*;
import static com.github.chenzm77.refund.types.common.Constants.RefundStatus.*;

import static com.github.chenzm77.refund.types.common.Constants.MqTag.*;

@Service
@RequiredArgsConstructor
public class RefundApplicationService {
    private final RefundOrderRepository refunds;
    private final OrderProvider orders;
    private final RefundProcessingService processing;

    public ApplyRefundResponseDTO applyForRefundOrder(ApplyRefundCommandDTO request, Long userId) {
        if (request.getOrderId() == null || userId == null)
            throw failure(ResponseCode.INVALID_PARAMETER);
        RefundOrder existing = refunds.findByOrderId(request.getOrderId());
        if (existing != null) {
            existing.assertOwner(userId);
            if (!CANCEL_REJECTED.equals(existing.getStatus()))
                return applicationResult(existing);
        }
        // 查询在本地写事务外完成。发货窗口最终仍由 Fulfillment 裁决。
        var order = orders.getOwnedOrder(request.getOrderId(), userId);
        RefundType type = switch (order.status()) {
            case "WAIT_SHIP" -> BEFORE_SHIPMENT_REFUND;
            case "ARRIVED", "RECEIVED" -> RETURN_AND_REFUND;
            default -> null;
        };
        if (existing != null && type != RETURN_AND_REFUND)
            return applicationResult(existing);
        if (type == null)
            throw failure(ResponseCode.REFUND_STATUS_INVALID);
        return applicationResult(processing.openApplication(order, request.getReason(), type));
    }

    @Transactional
    public void approveRefund(ApproveRefundCommandDTO request, Long operatorId) {
        RefundOrder refund = require(refunds.lockById(request.getRefundId()));
        refund.approve(operatorId, request.getVersion());
        refunds.update(refund);
        processing.publishProgress(REFUND_APPROVED, refund, null);
    }

    @Transactional
    public void rejectRefund(RejectRefundCommandDTO request, Long operatorId) {
        RefundOrder refund = require(refunds.lockById(request.getRefundId()));
        refund.reject(operatorId, request.getRejectReason(), request.getVersion());
        refunds.update(refund);
        processing.publishProgress(REFUND_REJECTED, refund, refund.getRejectReason());
    }

    @Transactional
    public void shipRefundGoods(ShipRefundGoodsCommandDTO request, Long userId) {
        RefundOrder refund = require(request.getRefundId() == null
                ? refunds.lockByRefundNo(request.getRefundNo()) : refunds.lockById(request.getRefundId()));
        refund.assertOwner(userId);
        refund.shipGoods(request.getReturnLogisticsCompany(), request.getReturnLogisticsNo(), request.getVersion());
        refunds.update(refund);
    }

    @Transactional
    public void confirmReturnReceived(ConfirmReturnReceivedDTO request, Long operatorId) {
        RefundOrder refund = require(refunds.lockById(request.getRefundId()));
        refund.confirmReturnReceived(operatorId, request.getRestock(), request.getVersion());
        refunds.update(refund);
        processing.publishPaymentRequest(refund);
    }

    @Transactional
    public void retryRefund(RetryRefundDTO request) {
        RefundOrder refund = require(refunds.lockById(request.getRefundId()));
        refund.retry(request.getVersion());
        refunds.update(refund);
        processing.publishPaymentRequest(refund);
    }

    public RefundDTO queryRefund(QueryRefundRequestDTO request, Long userId) {
        RefundOrder refund = query(request);
        refund.assertOwner(userId);
        return toDto(refund);
    }

    public RefundDTO queryAdminRefund(QueryRefundRequestDTO request) {
        return toDto(query(request));
    }

    public List<RefundDTO> listRefunds(ListRefundsRequestDTO request) {
        int page = request.getPage() == null ? 1 : request.getPage();
        int size = request.getPageSize() == null ? 20 : request.getPageSize();
        if (page < 1 || size < 1 || size > 100) throw failure(ResponseCode.INVALID_PARAMETER);
        return refunds.list(request.getStatus(), size, (long) (page - 1) * size).stream().map(this::toDto).toList();
    }

    private RefundOrder query(QueryRefundRequestDTO request) {
        if (request.getRefundId() != null) return require(refunds.findById(request.getRefundId()));
        if (request.getRefundNo() != null) return require(refunds.findByRefundNo(request.getRefundNo()));
        if (request.getOrderId() != null) return require(refunds.findByOrderId(request.getOrderId()));
        throw failure(ResponseCode.INVALID_PARAMETER);
    }

    private ApplyRefundResponseDTO applicationResult(RefundOrder refund) {
        return ApplyRefundResponseDTO.builder().refundId(refund.getId()).refundNo(refund.getRefundNo())
                .status(refund.getStatus()).build();
    }

    private RefundDTO toDto(RefundOrder refund) {
        return RefundDTO.builder().id(refund.getId()).refundNo(refund.getRefundNo()).orderId(refund.getOrderId())
                .userId(refund.getUserId()).reason(refund.getReason()).status(refund.getStatus())
                .refundType(refund.getRefundType().name()).refundAmount(refund.getRefundAmount())
                .approveUserId(refund.getApproveUserId()).approveTime(refund.getApproveTime())
                .rejectReason(refund.getRejectReason()).failReason(refund.getFailReason())
                .returnLogisticsCompany(refund.getReturnLogisticsCompany()).returnLogisticsNo(refund.getReturnLogisticsNo())
                .returnShipTime(refund.getReturnShipTime()).inspectionTime(refund.getInspectionTime())
                .inspectionUserId(refund.getInspectionUserId()).restock(refund.getRestock())
                .refundTime(refund.getRefundTime()).version(refund.getVersion())
                .createTime(refund.getCreateTime()).updateTime(refund.getUpdateTime()).build();
    }

    private RefundOrder require(RefundOrder refund) {
        if (refund == null) throw failure(ResponseCode.REFUND_NOT_FOUND);
        return refund;
    }

    private AppException failure(ResponseCode code) {
        return new AppException(code.getCode(), code.getInfo(), code.getCategory());
    }
}
