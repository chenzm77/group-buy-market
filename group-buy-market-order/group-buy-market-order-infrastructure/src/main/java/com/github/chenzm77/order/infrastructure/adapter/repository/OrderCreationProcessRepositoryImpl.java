package com.github.chenzm77.order.infrastructure.adapter.repository;

import com.github.chenzm77.order.app.port.OrderCreationProcessRepository;
import com.github.chenzm77.order.app.process.model.OrderCreationProcessState;
import com.github.chenzm77.order.infrastructure.dao.mapper.OrderCreationProcessMapper;
import com.github.chenzm77.order.infrastructure.dao.po.OrderCreationProcessPO;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Repository;

import jakarta.annotation.Resource;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

@Repository
public class OrderCreationProcessRepositoryImpl implements OrderCreationProcessRepository {

    @Resource
    private OrderCreationProcessMapper mapper;

    @Override
    public OrderCreationProcessState findByRequestId(String requestId) {
        return toEntity(mapper.selectByRequestId(requestId));
    }

    @Override
    public OrderCreationProcessState findByRequestIdForUpdate(String requestId) {
        return toEntity(mapper.selectByRequestIdForUpdate(requestId));
    }

    @Override
    public OrderCreationProcessState findByOrderId(Long orderId) {
        return toEntity(mapper.selectByOrderId(orderId));
    }

    @Override
    public boolean saveIfAbsent(OrderCreationProcessState process) {
        try {
            return mapper.insert(toPO(process)) == 1;
        } catch (DuplicateKeyException duplicate) {
            return false;
        }
    }

    @Override
    public int update(OrderCreationProcessState process) {
        return mapper.update(toPO(process));
    }

    @Override
    public int tryAcquireExpiredLease(Long orderId, String newOwner, long newLeaseUntil, long nowSeconds) {
        return mapper.tryAcquireExpiredLease(orderId, newOwner, newLeaseUntil, nowSeconds);
    }

    @Override
    public int renewLease(Long orderId, String owner, long newLeaseUntil, long nowSeconds) {
        return mapper.renewLease(orderId, owner, newLeaseUntil, nowSeconds);
    }

    @Override
    public int markProgress(Long orderId, String owner, long nowSeconds, String technicalError) {
        return mapper.markProgress(orderId, owner, nowSeconds, technicalError);
    }

    @Override
    public int casToCommitted(Long orderId, String owner, long nowSeconds) {
        return mapper.casToCommitted(orderId, owner, nowSeconds);
    }

    @Override
    public int casToAbortedByOwner(Long orderId, String owner, String code, String reason, long nowSeconds) {
        return mapper.casToAbortedByOwner(orderId, owner, code, reason, nowSeconds);
    }

    @Override
    public int casToAbortedByRecovery(Long orderId, String code, String reason, long nowSeconds) {
        return mapper.casToAbortedByRecovery(orderId, code, reason, nowSeconds);
    }

    @Override
    public List<OrderCreationProcessState> findRecoverable(long nowSeconds, long afterOrderId, int limit) {
        List<OrderCreationProcessPO> pos = mapper.selectRecoverable(nowSeconds, afterOrderId, limit);
        if (pos == null || pos.isEmpty()) {
            return Collections.emptyList();
        }
        return pos.stream().map(this::toEntity).collect(Collectors.toList());
    }

    private OrderCreationProcessState toEntity(OrderCreationProcessPO p) {
        if (p == null) {
            return null;
        }
        return OrderCreationProcessState.builder()
                .requestId(p.getRequestId()).orderId(p.getOrderId()).userId(p.getUserId())
                .orderType(p.getOrderType()).userCouponId(p.getUserCouponId()).groupAction(p.getGroupAction())
                .targetTeamId(p.getTargetTeamId()).requestFingerprint(p.getRequestFingerprint())
                .requestSnapshotJson(p.getRequestSnapshotJson()).priceSnapshotJson(p.getPriceSnapshotJson()).addressSnapshotJson(p.getAddressSnapshotJson())
                .payableAmount(p.getPayableAmount()).quoteExpireAt(p.getQuoteExpireAt()).status(p.getStatus())
                .ownerToken(p.getOwnerToken()).leaseUntil(p.getLeaseUntil()).decisionDeadline(p.getDecisionDeadline())
                .lastProgressAt(p.getLastProgressAt()).failureCode(p.getFailureCode()).failureReason(p.getFailureReason())
                .lastTechnicalError(p.getLastTechnicalError()).retryCount(p.getRetryCount()).version(p.getVersion())
                .createTime(p.getCreateTime()).updateTime(p.getUpdateTime())
                .build();
    }

    private OrderCreationProcessPO toPO(OrderCreationProcessState e) {
        OrderCreationProcessPO p = new OrderCreationProcessPO();
        p.setRequestId(e.getRequestId()); p.setOrderId(e.getOrderId());
        p.setUserId(e.getUserId()); p.setOrderType(e.getOrderType()); p.setUserCouponId(e.getUserCouponId());
        p.setGroupAction(e.getGroupAction()); p.setTargetTeamId(e.getTargetTeamId());
        p.setRequestFingerprint(e.getRequestFingerprint()); p.setRequestSnapshotJson(e.getRequestSnapshotJson());
        p.setPriceSnapshotJson(e.getPriceSnapshotJson()); p.setAddressSnapshotJson(e.getAddressSnapshotJson()); p.setPayableAmount(e.getPayableAmount());
        p.setQuoteExpireAt(e.getQuoteExpireAt()); p.setStatus(e.getStatus()); p.setOwnerToken(e.getOwnerToken());
        p.setLeaseUntil(e.getLeaseUntil()); p.setDecisionDeadline(e.getDecisionDeadline());
        p.setLastProgressAt(e.getLastProgressAt()); p.setFailureCode(e.getFailureCode());
        p.setFailureReason(e.getFailureReason()); p.setLastTechnicalError(e.getLastTechnicalError());
        p.setRetryCount(e.getRetryCount()); p.setVersion(e.getVersion());
        p.setCreateTime(e.getCreateTime()); p.setUpdateTime(e.getUpdateTime());
        return p;
    }
}
