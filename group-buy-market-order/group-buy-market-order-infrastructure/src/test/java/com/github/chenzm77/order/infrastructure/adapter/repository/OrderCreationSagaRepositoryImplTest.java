package com.github.chenzm77.order.infrastructure.adapter.repository;

import com.github.chenzm77.order.app.process.model.OrderCreationSaga;
import com.github.chenzm77.order.infrastructure.dao.OrderCreationSagaMapper;
import com.github.chenzm77.order.infrastructure.dao.po.OrderCreationSagaPO;
import com.github.chenzm77.order.types.common.Constants;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.lang.reflect.Field;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class OrderCreationSagaRepositoryImplTest {

    @Mock
    private OrderCreationSagaMapper mapper;

    private OrderCreationSagaRepositoryImpl repository;

    @BeforeEach
    void setUp() throws Exception {
        repository = new OrderCreationSagaRepositoryImpl();
        Field field = OrderCreationSagaRepositoryImpl.class.getDeclaredField("sagaMapper");
        field.setAccessible(true);
        field.set(repository, mapper);
    }

    @Test
    void saveBackfillsGeneratedId() {
        OrderCreationSaga saga = OrderCreationSaga.start(
                "request-1", 1L, Constants.OrderType.NORMAL, null, "fingerprint");
        doAnswer(invocation -> {
            OrderCreationSagaPO po = invocation.getArgument(0);
            po.setId(42L);
            return null;
        }).when(mapper).insert(org.mockito.ArgumentMatchers.any(OrderCreationSagaPO.class));

        assertTrue(repository.saveIfAbsent(saga));
        assertEquals(Long.valueOf(42L), saga.getId());
        assertEquals(Long.valueOf(0L), saga.getVersion());
    }

    @Test
    void updatePassesEveryRecoveryFieldAndVersion() {
        OrderCreationSaga saga = OrderCreationSaga.start(
                "request-2", 1L, Constants.OrderType.GROUP_BUY, 5L, "fingerprint");
        saga.setId(10L);
        saga.setOrderId(20L);
        saga.setOrderInventoryId(30L);
        saga.setTeamId(40L);
        saga.setTeamMemberId(50L);
        saga.completeForwardStep(Constants.OrderCreationStep.ORDER_CREATED);
        when(mapper.updateSaga(org.mockito.ArgumentMatchers.any(OrderCreationSagaPO.class))).thenReturn(1);

        assertEquals(1, repository.update(saga));

        ArgumentCaptor<OrderCreationSagaPO> captor = ArgumentCaptor.forClass(OrderCreationSagaPO.class);
        verify(mapper).updateSaga(captor.capture());
        OrderCreationSagaPO po = captor.getValue();
        assertEquals(Long.valueOf(20L), po.getOrderId());
        assertEquals(Long.valueOf(30L), po.getOrderInventoryId());
        assertEquals(Long.valueOf(40L), po.getTeamId());
        assertEquals(Long.valueOf(50L), po.getTeamMemberId());
        assertEquals(Long.valueOf(0L), po.getVersion());
    }
}
