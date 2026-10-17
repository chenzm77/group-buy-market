package com.github.chenzm77.refund.domain.service.impl;

import com.github.chenzm77.refund.domain.refund.model.aggregate.RefundOrder;
import com.github.chenzm77.refund.domain.acl.OrderProvider;
import com.github.chenzm77.refund.domain.refund.repository.RefundOrderRepository;
import com.github.chenzm77.refund.domain.service.RefundDomainService;
import com.github.chenzm77.refund.types.enums.ResponseCode;
import com.github.chenzm77.common.exception.AppException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import jakarta.annotation.Resource;
import java.util.UUID;

@Slf4j
@Service
public class RefundDomainServiceImpl implements RefundDomainService {

    @Resource
    private RefundOrderRepository refundOrderRepository;
    @Resource
    private OrderProvider orderProvider;

    @Override
    public RefundOrder applyForUser(Long orderId, Long userId, String reason) {
        orderProvider.assertOrderOwner(orderId, userId);
        RefundOrder order = apply(orderId, userId, reason);
        order.assertOwner(userId);
        return order;
    }

    @Override
    public RefundOrder apply(Long orderId, Long userId, String reason) {
        RefundOrder existing = refundOrderRepository.findByOrderId(orderId);
        if (existing != null) {
            log.debug("event=refund.application.reused orderId={}", orderId);
            return existing;
        }
        RefundOrder order = RefundOrder.apply(UUID.randomUUID().toString().replace("-", ""), orderId, userId, reason);
        refundOrderRepository.save(order);
        log.info("event=refund.application.staged orderId={} userId={}", orderId, userId);
        return order;
    }

    @Override
    public RefundOrder approve(Long refundId, Long approveUserId) {
        RefundOrder o = get(refundId, null);
        o.approve(approveUserId);
        refundOrderRepository.update(o);
        log.info("event=refund.approve.staged refundId={} orderId={}", o.getId(), o.getOrderId());
        return o;
    }

    @Override
    public RefundOrder reject(Long refundId, String rejectReason) {
        RefundOrder o = get(refundId, null);
        o.reject(rejectReason);
        refundOrderRepository.update(o);
        log.info("event=refund.reject.staged refundId={} orderId={}", o.getId(), o.getOrderId());
        return o;
    }

    @Override
    public RefundOrder shipGoods(Long refundId, String refundNo, String logisticsCompany, String logisticsNo, Long userId) {
        RefundOrder o = getForUser(refundId, refundNo, userId);
        o.shipGoods(logisticsCompany, logisticsNo);
        refundOrderRepository.update(o);
        log.info("event=refund.return_shipped.staged refundId={} orderId={}", o.getId(), o.getOrderId());
        return o;
    }

    @Override
    public RefundOrder execute(Long refundId, String refundNo) {
        RefundOrder o = get(refundId, refundNo);
        o.refunding();
        refundOrderRepository.update(o);
        log.info("event=refund.execution.staged refundId={} orderId={}", o.getId(), o.getOrderId());
        return o;
    }

    @Override
    public RefundOrder successByRefundNo(String refundNo) {
        RefundOrder o = get(null, refundNo);
        o.success();
        refundOrderRepository.update(o);
        log.info("event=refund.success.staged refundId={} orderId={}", o.getId(), o.getOrderId());
        return o;
    }

    @Override
    public RefundOrder failByRefundNo(String refundNo, String failReason) {
        RefundOrder o = get(null, refundNo);
        o.fail(failReason);
        refundOrderRepository.update(o);
        log.warn("event=refund.failure.staged refundId={} orderId={}", o.getId(), o.getOrderId());
        return o;
    }

    @Override
    public RefundOrder get(Long refundId, String refundNo) {
        RefundOrder o = refundId != null
                ? refundOrderRepository.findById(refundId)
                : refundOrderRepository.findByRefundNo(refundNo);
        log.debug("event=refund.queried refundId={} found={}", refundId, o != null);
        if (o == null)
            throw new AppException(
                    ResponseCode.REFUND_NOT_FOUND.getCode(),
                    ResponseCode.REFUND_NOT_FOUND.getInfo(),
                    ResponseCode.REFUND_NOT_FOUND.getCategory());
        return o;
    }

    @Override
    public RefundOrder findByOrderId(Long orderId) {
        log.debug("event=refund.query_by_order orderId={}", orderId);
        return refundOrderRepository.findByOrderId(orderId);
    }

    @Override
    public RefundOrder getForUser(Long refundId, String refundNo, Long userId) {
        RefundOrder order = get(refundId, refundNo);
        order.assertOwner(userId);
        return order;
    }

}
