package com.github.chenzm77.order.app.process;

import com.github.chenzm77.order.app.port.IntegrationMessagePublisher;
import com.github.chenzm77.order.domain.order.model.aggregate.Order;
import com.github.chenzm77.order.domain.order.repository.OrderRepository;
import com.github.chenzm77.order.app.process.model.OrderCreationSaga;
import com.github.chenzm77.order.app.port.OrderCreationSagaRepository;
import com.github.chenzm77.order.types.common.Constants;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OrderCreationTransactionsTest {

    @Mock private OrderCreationSagaRepository sagaRepository;
    @Mock private OrderRepository orderRepository;
    @Mock private IntegrationMessagePublisher messagePublisher;

    private OrderCreationTransactions service;

    @BeforeEach
    void setUp() throws Exception {
        service = new OrderCreationTransactions();
        inject("sagaRepository", sagaRepository);
        inject("orderRepository", orderRepository);
        inject("messagePublisher", messagePublisher);
    }

    @Test
    void everyMutatingEntryPointUsesIndependentShortTransaction() throws Exception {
        String[] methods = {
                "getOrCreate", "checkpoint", "createOrderAndCheckpoint",
                "completeCreation", "beginCompensation", "recordCompensationFailure",
                "completeCompensation"
        };
        for (String methodName : methods) {
            Method method = findMethod(methodName);
            Transactional transactional = method.getAnnotation(Transactional.class);
            assertNotNull(transactional, methodName + " must be transactional");
            assertEquals(Propagation.REQUIRES_NEW, transactional.propagation(), methodName);
        }
    }

    @Test
    void completeCreationCommitsOrderSagaAndDelayedCommandTogether() {
        OrderCreationSaga saga = runningSaga(Constants.OrderCreationStep.RESOURCES_BINDING);
        Order order = Order.createCreating("request-1", 1L, Constants.OrderType.NORMAL,
                10L, 20L, null, null, null, 1, 1000L, 9L);
        order.setId(88L);
        saga.setOrderId(88L);
        when(sagaRepository.findByRequestIdForUpdate("request-1")).thenReturn(saga);
        when(sagaRepository.update(any(OrderCreationSaga.class))).thenReturn(1);
        when(orderRepository.findById(88L)).thenReturn(order);
        doAnswer(invocation -> {
            order.setStatus(Constants.OrderStatus.CREATED);
            return 1;
        }).when(orderRepository).casUpdateStatus(
                88L, Constants.OrderStatus.CREATING, Constants.OrderStatus.CREATED);

        Order result = service.completeCreation("request-1");

        assertEquals(Constants.OrderStatus.CREATED, result.getStatus());
        assertEquals(Constants.OrderCreationSagaStatus.COMPLETED, saga.getStatus());
        assertEquals(Constants.OrderCreationStep.COMPLETED, saga.getLastCompletedStep());
        verify(messagePublisher).publishDelay(
                eq(Constants.MqTopic.ORDER_COMMAND), eq(Constants.MqTag.CANCEL_UNPAID_ORDER),
                any(), eq("88"), anyString(), eq(null), anyLong());
    }

    @Test
    void groupCheckpointPersistsRemoteResourceIds() {
        OrderCreationSaga saga = runningSaga(Constants.OrderCreationStep.INVENTORY_RESERVED);
        when(sagaRepository.findByRequestIdForUpdate("request-1")).thenReturn(saga);
        when(sagaRepository.update(any(OrderCreationSaga.class))).thenReturn(1);

        service.checkpoint("request-1", Constants.OrderCreationStep.GROUP_RESERVED, current -> {
            current.setTeamId(101L);
            current.setTeamMemberId(102L);
        });

        ArgumentCaptor<OrderCreationSaga> captor = ArgumentCaptor.forClass(OrderCreationSaga.class);
        verify(sagaRepository).update(captor.capture());
        assertEquals(Long.valueOf(101L), captor.getValue().getTeamId());
        assertEquals(Long.valueOf(102L), captor.getValue().getTeamMemberId());
        assertEquals(Constants.OrderCreationStep.GROUP_RESERVED, captor.getValue().getLastCompletedStep());
    }

    private OrderCreationSaga runningSaga(String completedStep) {
        OrderCreationSaga saga = OrderCreationSaga.start(
                "request-1", 1L, Constants.OrderType.NORMAL, null, "fingerprint");
        saga.setId(1L);
        saga.completeForwardStep(completedStep);
        return saga;
    }

    private Method findMethod(String name) {
        for (Method method : OrderCreationTransactions.class.getDeclaredMethods()) {
            if (method.getName().equals(name)) {
                return method;
            }
        }
        throw new AssertionError("Method not found: " + name);
    }

    private void inject(String fieldName, Object value) throws Exception {
        Field field = OrderCreationTransactions.class.getDeclaredField(fieldName);
        field.setAccessible(true);
        field.set(service, value);
    }
}
