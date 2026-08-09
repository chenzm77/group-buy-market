package com.github.chenzm77.order.infrastructure.adapter.repository;

import com.github.chenzm77.order.domain.service.saga.model.aggregate.OrderCreateSaga;
import com.github.chenzm77.order.domain.service.saga.repository.OrderCreateSagaRepository;
import com.github.chenzm77.order.infrastructure.dao.OrderCreateSagaMapper;
import com.github.chenzm77.order.infrastructure.dao.po.OrderCreateSagaPO;
import org.springframework.stereotype.Repository;

import javax.annotation.Resource;
import java.util.List;
import java.util.stream.Collectors;

@Repository
public class OrderCreateSagaRepositoryImpl implements OrderCreateSagaRepository {

    @Resource
    private OrderCreateSagaMapper sagaMapper;

    @Override
    public OrderCreateSaga findByRequestId(String requestId) {
        return toEntity(sagaMapper.selectByRequestId(requestId));
    }

    @Override
    public void save(OrderCreateSaga saga) {
        sagaMapper.insert(toPO(saga));
    }

    @Override
    public int updatePhaseCas(Long id, String fromPhase, String toPhase) {
        OrderCreateSaga s = findByIdInternal(id);
        Long version = s == null ? null : s.getVersion();
        return sagaMapper.updatePhaseCas(id, fromPhase, toPhase, version);
    }

    @Override
    public void update(OrderCreateSaga saga) {
        sagaMapper.updateSaga(toPO(saga));
    }

    @Override
    public List<OrderCreateSaga> findCompensating() {
        return sagaMapper.selectCompensating().stream()
                .map(this::toEntity)
                .collect(Collectors.toList());
    }

    private OrderCreateSaga findByIdInternal(Long id) {
        // 通过 updateSaga 的 where 无需先查；updatePhaseCas 需要 version
        // 此处按 requestId 无法；简化：直接由调用方传入 version
        return null;
    }

    private OrderCreateSagaPO toPO(OrderCreateSaga s) {
        if (s == null) return null;
        return OrderCreateSagaPO.builder()
                .id(s.getId()).requestId(s.getRequestId()).orderId(s.getOrderId())
                .userId(s.getUserId()).orderType(s.getOrderType())
                .orderInventoryId(s.getOrderInventoryId()).teamId(s.getTeamId()).teamMemberId(s.getTeamMemberId())
                .userCouponId(s.getUserCouponId()).currentPhase(s.getCurrentPhase()).sagaStatus(s.getSagaStatus())
                .requestFingerprint(s.getRequestFingerprint()).lastError(s.getLastError()).retryCount(s.getRetryCount())
                .version(s.getVersion()).createTime(s.getCreateTime()).updateTime(s.getUpdateTime())
                .build();
    }

    private OrderCreateSaga toEntity(OrderCreateSagaPO p) {
        if (p == null) return null;
        return OrderCreateSaga.builder()
                .id(p.getId()).requestId(p.getRequestId()).orderId(p.getOrderId())
                .userId(p.getUserId()).orderType(p.getOrderType())
                .orderInventoryId(p.getOrderInventoryId()).teamId(p.getTeamId()).teamMemberId(p.getTeamMemberId())
                .userCouponId(p.getUserCouponId()).currentPhase(p.getCurrentPhase()).sagaStatus(p.getSagaStatus())
                .requestFingerprint(p.getRequestFingerprint()).lastError(p.getLastError()).retryCount(p.getRetryCount())
                .version(p.getVersion()).createTime(p.getCreateTime()).updateTime(p.getUpdateTime())
                .build();
    }
}
