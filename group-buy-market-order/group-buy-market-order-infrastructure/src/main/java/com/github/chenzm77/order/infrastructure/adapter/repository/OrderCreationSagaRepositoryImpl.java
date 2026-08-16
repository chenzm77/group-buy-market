package com.github.chenzm77.order.infrastructure.adapter.repository;

import com.github.chenzm77.order.app.process.model.OrderCreationSaga;
import com.github.chenzm77.order.app.port.OrderCreationSagaRepository;
import com.github.chenzm77.order.infrastructure.dao.OrderCreationSagaMapper;
import com.github.chenzm77.order.infrastructure.dao.po.OrderCreationSagaPO;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Repository;

import javax.annotation.Resource;
import java.util.List;
import java.util.stream.Collectors;

@Repository
public class OrderCreationSagaRepositoryImpl implements OrderCreationSagaRepository {

    @Resource
    private OrderCreationSagaMapper sagaMapper;

    @Override
    public OrderCreationSaga findByRequestId(String requestId) {
        return toEntity(sagaMapper.selectByRequestId(requestId));
    }

    @Override
    public OrderCreationSaga findByRequestIdForUpdate(String requestId) {
        return toEntity(sagaMapper.selectByRequestIdForUpdate(requestId));
    }

    @Override
    public boolean saveIfAbsent(OrderCreationSaga saga) {
        OrderCreationSagaPO po = toPO(saga);
        try {
            sagaMapper.insert(po);
        } catch (DuplicateKeyException duplicateRequestId) {
            return false;
        }
        saga.setId(po.getId());
        saga.setVersion(po.getVersion());
        return true;
    }

    @Override
    public int update(OrderCreationSaga saga) {
        return sagaMapper.updateSaga(toPO(saga));
    }

    @Override
    public List<OrderCreationSaga> findCompensating() {
        return sagaMapper.selectCompensating().stream()
                .map(this::toEntity)
                .collect(Collectors.toList());
    }

    private OrderCreationSagaPO toPO(OrderCreationSaga saga) {
        if (saga == null) {
            return null;
        }
        return OrderCreationSagaPO.builder()
                .id(saga.getId())
                .requestId(saga.getRequestId())
                .orderId(saga.getOrderId())
                .userId(saga.getUserId())
                .orderType(saga.getOrderType())
                .orderInventoryId(saga.getOrderInventoryId())
                .teamId(saga.getTeamId())
                .teamMemberId(saga.getTeamMemberId())
                .userCouponId(saga.getUserCouponId())
                .lastCompletedStep(saga.getLastCompletedStep())
                .status(saga.getStatus())
                .requestFingerprint(saga.getRequestFingerprint())
                .lastError(saga.getLastError())
                .retryCount(saga.getRetryCount())
                .version(saga.getVersion())
                .createTime(saga.getCreateTime())
                .updateTime(saga.getUpdateTime())
                .build();
    }

    private OrderCreationSaga toEntity(OrderCreationSagaPO po) {
        if (po == null) {
            return null;
        }
        return OrderCreationSaga.builder()
                .id(po.getId())
                .requestId(po.getRequestId())
                .orderId(po.getOrderId())
                .userId(po.getUserId())
                .orderType(po.getOrderType())
                .orderInventoryId(po.getOrderInventoryId())
                .teamId(po.getTeamId())
                .teamMemberId(po.getTeamMemberId())
                .userCouponId(po.getUserCouponId())
                .lastCompletedStep(po.getLastCompletedStep())
                .status(po.getStatus())
                .requestFingerprint(po.getRequestFingerprint())
                .lastError(po.getLastError())
                .retryCount(po.getRetryCount())
                .version(po.getVersion())
                .createTime(po.getCreateTime())
                .updateTime(po.getUpdateTime())
                .build();
    }
}
