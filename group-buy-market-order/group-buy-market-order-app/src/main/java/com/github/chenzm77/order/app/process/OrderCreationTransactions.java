package com.github.chenzm77.order.app.process;

import com.github.chenzm77.order.app.message.CancelUnpaidOrderMessage;
import com.github.chenzm77.order.app.port.IntegrationMessagePublisher;
import com.github.chenzm77.order.domain.order.model.aggregate.Order;
import com.github.chenzm77.order.domain.order.repository.OrderRepository;
import com.github.chenzm77.order.app.process.model.OrderCreationSaga;
import com.github.chenzm77.order.app.port.OrderCreationSagaRepository;
import com.github.chenzm77.order.types.common.Constants;
import com.github.chenzm77.order.types.enums.ResponseCode;
import com.github.chenzm77.order.types.exception.AppException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.util.function.Consumer;

/**
 * Owns the short local transactions of the order-creation Saga.
 *
 * <p>No RPC is allowed in this class. The coordinator performs remote calls and
 * invokes this service only after a remote step succeeds. Each public method
 * therefore commits one durable local checkpoint independently.</p>
 */
@Component
public class OrderCreationTransactions {

    @Resource
    private OrderCreationSagaRepository sagaRepository;

    @Resource
    private OrderRepository orderRepository;

    @Resource
    private IntegrationMessagePublisher messagePublisher;

    public OrderCreationSaga find(String requestId) {
        return sagaRepository.findByRequestId(requestId);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public OrderCreationSaga getOrCreate(String requestId, Long userId, String orderType,
                                         Long userCouponId, String fingerprint) {
        OrderCreationSaga existing = sagaRepository.findByRequestIdForUpdate(requestId);
        if (existing != null) {
            return existing;
        }

        OrderCreationSaga candidate = OrderCreationSaga.start(
                requestId, userId, orderType, userCouponId, fingerprint);
        if (sagaRepository.saveIfAbsent(candidate)) {
            return candidate;
        }

        existing = sagaRepository.findByRequestIdForUpdate(requestId);
        if (existing == null) {
            throw new AppException(ResponseCode.SYSTEM_ERROR.getCode(),
                    "Failed to load concurrent order-creation Saga");
        }
        return existing;
    }

    /** 在独立短事务中记录一个远程步骤已经成功。 */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public OrderCreationSaga checkpoint(String requestId, String step,
                                        Consumer<OrderCreationSaga> saveRemoteResult) {
        OrderCreationSaga saga = lockRunning(requestId);
        if (saga.hasCompleted(step)) {
            return saga;
        }
        saveRemoteResult.accept(saga);
        return advance(saga, step);
    }

    /** Atomically inserts the CREATING order and links it to the Saga row. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Order createOrderAndCheckpoint(String requestId, Order newOrder) {
        OrderCreationSaga saga = lockRunning(requestId);
        if (saga.hasCompleted(Constants.OrderCreationStep.ORDER_CREATED) && saga.getOrderId() != null) {
            return requireOrder(saga.getOrderId());
        }

        Order order = orderRepository.findByRequestId(requestId);
        if (order == null) {
            order = newOrder;
            orderRepository.save(order);
        }
        if (order.getId() == null) {
            throw new AppException(ResponseCode.SYSTEM_ERROR.getCode(),
                    "Order repository did not return the generated orderId");
        }

        saga.setOrderId(order.getId());
        advance(saga, Constants.OrderCreationStep.ORDER_CREATED);
        return order;
    }

    /**
     * Atomically exposes the order, completes the Saga, and writes the delayed
     * cancel command to Outbox.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Order completeCreation(String requestId) {
        OrderCreationSaga saga = sagaRepository.findByRequestIdForUpdate(requestId);
        if (saga == null) {
            throw sagaNotFound(requestId);
        }
        if (saga.isCompleted()) {
            return requireOrder(saga.getOrderId());
        }
        requireRunning(saga);
        if (!saga.hasCompleted(Constants.OrderCreationStep.RESOURCES_BINDING)) {
            throw new AppException("SAGA_STEP_INVALID", "Resources have not been bound");
        }

        Order order = requireOrder(saga.getOrderId());
        if (Constants.OrderStatus.CREATING.equals(order.getStatus())) {
            int changed = orderRepository.casUpdateStatus(order.getId(),
                    Constants.OrderStatus.CREATING, Constants.OrderStatus.CREATED);
            if (changed != 1) {
                throw new AppException(ResponseCode.ORDER_STATUS_INVALID.getCode(),
                        "Failed to expose the created order");
            }
        } else if (!Constants.OrderStatus.CREATED.equals(order.getStatus())) {
            throw new AppException(ResponseCode.ORDER_STATUS_INVALID.getCode(),
                    "Unexpected order status while completing Saga: " + order.getStatus());
        }

        saga.complete();
        updateOrThrow(saga);

        long deliverAt = order.getCreateTime() + 15 * 60;
        long deadlineAtMs = deliverAt * 1000L;
        messagePublisher.publishDelay(
                Constants.MqTopic.ORDER_COMMAND,
                Constants.MqTag.CANCEL_UNPAID_ORDER,
                CancelUnpaidOrderMessage.builder()
                        .orderId(order.getId())
                        .expectedStatus(Constants.OrderStatus.CREATED)
                        .deadlineAt(deadlineAtMs)
                        .build(),
                String.valueOf(order.getId()),
                "CancelUnpaidOrder:" + order.getId() + ":" + deadlineAtMs,
                null,
                deliverAt);
        return requireOrder(order.getId());
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public OrderCreationSaga beginCompensation(String requestId, String error) {
        OrderCreationSaga saga = sagaRepository.findByRequestIdForUpdate(requestId);
        if (saga == null) {
            throw sagaNotFound(requestId);
        }
        if (saga.isCompleted() || saga.isCompensated() || saga.isCompensating()) {
            return saga;
        }
        saga.beginCompensation(error);
        updateOrThrow(saga);
        return saga;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordCompensationFailure(String requestId, String error) {
        OrderCreationSaga saga = sagaRepository.findByRequestIdForUpdate(requestId);
        if (saga == null || !saga.isCompensating()) {
            return;
        }
        saga.recordCompensationFailure(error);
        updateOrThrow(saga);
    }

    /** Atomically marks the local order failed and closes the compensation. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void completeCompensation(String requestId) {
        OrderCreationSaga saga = sagaRepository.findByRequestIdForUpdate(requestId);
        if (saga == null || saga.isCompensated()) {
            return;
        }
        if (!saga.isCompensating()) {
            throw new AppException("SAGA_STATUS_INVALID", "Saga is not compensating");
        }

        if (saga.getOrderId() != null) {
            Order order = requireOrder(saga.getOrderId());
            if (Constants.OrderStatus.CREATING.equals(order.getStatus())) {
                int changed = orderRepository.casUpdateStatus(order.getId(),
                        Constants.OrderStatus.CREATING, Constants.OrderStatus.CREATE_FAILED);
                if (changed != 1) {
                    throw new AppException(ResponseCode.ORDER_STATUS_INVALID.getCode(),
                            "Failed to mark the creating order as failed");
                }
            } else if (!Constants.OrderStatus.CREATE_FAILED.equals(order.getStatus())) {
                throw new AppException(ResponseCode.ORDER_STATUS_INVALID.getCode(),
                        "Cannot compensate order in status " + order.getStatus());
            }
        }

        saga.markCompensated();
        updateOrThrow(saga);
    }

    private OrderCreationSaga lockRunning(String requestId) {
        OrderCreationSaga saga = sagaRepository.findByRequestIdForUpdate(requestId);
        if (saga == null) {
            throw sagaNotFound(requestId);
        }
        requireRunning(saga);
        return saga;
    }

    private void requireRunning(OrderCreationSaga saga) {
        if (!saga.isRunning()) {
            throw new AppException("SAGA_STATUS_INVALID", "Saga is not running: " + saga.getStatus());
        }
    }

    private OrderCreationSaga advance(OrderCreationSaga saga, String targetStep) {
        saga.completeForwardStep(targetStep);
        updateOrThrow(saga);
        return saga;
    }

    private void updateOrThrow(OrderCreationSaga saga) {
        long expectedVersion = saga.getVersion() == null ? 0L : saga.getVersion();
        if (sagaRepository.update(saga) != 1) {
            throw new AppException("SAGA_CONCURRENT_UPDATE",
                    "Concurrent update of order-creation Saga " + saga.getRequestId());
        }
        saga.setVersion(expectedVersion + 1);
    }

    private Order requireOrder(Long orderId) {
        Order order = orderId == null ? null : orderRepository.findById(orderId);
        if (order == null) {
            throw new AppException(ResponseCode.ORDER_NOT_FOUND.getCode(),
                    ResponseCode.ORDER_NOT_FOUND.getInfo());
        }
        return order;
    }

    private AppException sagaNotFound(String requestId) {
        return new AppException("SAGA_NOT_FOUND", "Order-creation Saga not found: " + requestId);
    }
}
