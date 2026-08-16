package com.github.chenzm77.order.app.port;

import com.github.chenzm77.order.app.process.model.OrderCreationSaga;

import java.util.List;

public interface OrderCreationSagaRepository {

    OrderCreationSaga findByRequestId(String requestId);

    /** Used only inside a short local transaction before changing a checkpoint. */
    OrderCreationSaga findByRequestIdForUpdate(String requestId);

    /** Returns false when another request already inserted the same requestId. */
    boolean saveIfAbsent(OrderCreationSaga saga);

    /** Optimistic update of all mutable process fields. */
    int update(OrderCreationSaga saga);

    List<OrderCreationSaga> findCompensating();
}