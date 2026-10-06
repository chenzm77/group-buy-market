package com.github.chenzm77.inventory.infrastructure.adapter.repository;

import com.github.chenzm77.inventory.domain.orderinventory.model.aggregate.OrderInventory;
import com.github.chenzm77.inventory.infrastructure.dao.mapper.OrderInventoryMapper;
import com.github.chenzm77.inventory.infrastructure.dao.po.OrderInventoryPO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OrderInventoryRepositoryImplTest {

    @Mock private OrderInventoryMapper mapper;
    private OrderInventoryRepositoryImpl repository;

    @BeforeEach
    void setUp() throws Exception {
        repository = new OrderInventoryRepositoryImpl();
        java.lang.reflect.Field field = OrderInventoryRepositoryImpl.class.getDeclaredField("orderInventoryMapper");
        field.setAccessible(true);
        field.set(repository, mapper);
    }

    @Test
    void saveUsesOrderIdAsResourceBranchIdentity() {
        OrderInventory inventory = OrderInventory.builder().orderId(10001L).build();

        repository.save(inventory);

        ArgumentCaptor<OrderInventoryPO> captor = ArgumentCaptor.forClass(OrderInventoryPO.class);
        verify(mapper).insert(captor.capture());
        assertEquals(Long.valueOf(10001L), captor.getValue().getOrderId());
    }
}
