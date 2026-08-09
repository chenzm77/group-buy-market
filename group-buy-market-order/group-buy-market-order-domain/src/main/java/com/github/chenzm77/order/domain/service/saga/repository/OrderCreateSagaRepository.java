package com.github.chenzm77.order.domain.service.saga.repository;

import com.github.chenzm77.order.domain.service.saga.model.aggregate.OrderCreateSaga;

import java.util.List;

public interface OrderCreateSagaRepository {

    OrderCreateSaga findByRequestId(String requestId);

    void save(OrderCreateSaga saga);

    /** CAS：推进 current_phase */
    int updatePhaseCas(Long id, String fromPhase, String toPhase);

    /** 更新 Saga 整体状态（含 lastError/retryCount） */
    void update(OrderCreateSaga saga);

    /** 查询需要继续补偿的 Saga（COMPENSATING 且未完成） */
    List<OrderCreateSaga> findCompensating();
}
