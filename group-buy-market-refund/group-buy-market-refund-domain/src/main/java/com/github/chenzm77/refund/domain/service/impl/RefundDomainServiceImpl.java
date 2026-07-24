package com.github.chenzm77.refund.domain.service.impl;

import com.github.chenzm77.refund.domain.refund.model.aggregate.RefundOrder;
import com.github.chenzm77.refund.domain.refund.repository.RefundOrderRepository;
import com.github.chenzm77.refund.domain.service.RefundDomainService;
import com.github.chenzm77.refund.types.enums.ResponseCode;
import com.github.chenzm77.refund.types.exception.AppException;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.util.UUID;

@Service
public class RefundDomainServiceImpl implements RefundDomainService {

    @Resource
    private RefundOrderRepository refundOrderRepository;

    @Override
    public RefundOrder apply(Long orderId, Long userId, String reason) {
        RefundOrder existing = refundOrderRepository.findByOrderId(orderId);
        if (existing != null) {
            return existing;
        }
        RefundOrder refundOrder = RefundOrder.apply(UUID.randomUUID().toString().replace("-", ""), orderId, userId, reason);
        refundOrderRepository.save(refundOrder);
        return refundOrder;
    }

    @Override
    public RefundOrder approve(Long refundId, Long approveUserId) {
        RefundOrder refundOrder = get(refundId, null);
        refundOrder.approve(approveUserId);
        refundOrderRepository.update(refundOrder);
        return refundOrder;
    }

    @Override
    public RefundOrder reject(Long refundId, String rejectReason) {
        RefundOrder refundOrder = get(refundId, null);
        refundOrder.reject(rejectReason);
        refundOrderRepository.update(refundOrder);
        return refundOrder;
    }

    @Override
    public RefundOrder execute(Long refundId) {
        RefundOrder refundOrder = get(refundId, null);
        refundOrder.refunding();
        refundOrderRepository.update(refundOrder);
        return refundOrder;
    }

    @Override
    public RefundOrder success(Long refundId) {
        RefundOrder refundOrder = get(refundId, null);
        refundOrder.success();
        refundOrderRepository.update(refundOrder);
        return refundOrder;
    }

    @Override
    public RefundOrder get(Long refundId, String refundNo) {
        RefundOrder refundOrder = refundId != null ? refundOrderRepository.findById(refundId) : refundOrderRepository.findByRefundNo(refundNo);
        if (refundOrder == null) throw new AppException(ResponseCode.REFUND_NOT_FOUND.getCode(), ResponseCode.REFUND_NOT_FOUND.getInfo());
        return refundOrder;
    }
}
