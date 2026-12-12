package com.github.chenzm77.order.infrastructure.adapter.repository;

import com.github.chenzm77.order.domain.order.model.aggregate.Order;
import com.github.chenzm77.order.infrastructure.dao.mapper.OrderItemMapper;
import com.github.chenzm77.order.infrastructure.dao.mapper.OrderMapper;
import com.github.chenzm77.order.infrastructure.dao.po.OrderItemPO;
import com.github.chenzm77.order.infrastructure.dao.po.OrderPO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class OrderRepositoryImplTest {

    @Mock private OrderMapper orderMapper;
    @Mock private OrderItemMapper orderItemMapper;
    private OrderRepositoryImpl repository;

    @BeforeEach
    void setUp() throws Exception {
        repository = new OrderRepositoryImpl();
        inject("orderMapper", orderMapper);
        inject("orderItemMapper", orderItemMapper);
    }

    @Test
    void save_requiresAndKeepsPreallocatedOrderId() {
        Order order = Order.builder().id(10001L).requestId("r1").build();

        repository.save(order);

        ArgumentCaptor<OrderPO> captor = ArgumentCaptor.forClass(OrderPO.class);
        verify(orderMapper).insert(captor.capture());
        assertEquals(Long.valueOf(10001L), captor.getValue().getId());
        assertEquals(Long.valueOf(10001L), order.getId());
    }

    @Test
    void save_rejectsOrderWithoutProcessAllocatedId() {
        assertThrows(IllegalArgumentException.class,
                () -> repository.save(Order.builder().requestId("r1").build()));
        verifyNoInteractions(orderMapper);
    }

    @Test
    void findById_rehydratesOrderItems() {
        OrderPO order = new OrderPO();
        order.setId(10001L);
        order.setRequestId("r1");
        OrderItemPO first = item(10001L, 201L, 2);
        OrderItemPO second = item(10001L, 202L, 3);
        when(orderMapper.selectById(10001L)).thenReturn(order);
        when(orderItemMapper.selectByOrderId(10001L)).thenReturn(Arrays.asList(first, second));

        Order loaded = repository.findById(10001L);

        assertNotNull(loaded);
        assertEquals(2, loaded.getItems().size());
        assertEquals(Long.valueOf(201L), loaded.getItems().get(0).getSkuId());
        assertEquals(Integer.valueOf(5), Integer.valueOf(loaded.getItems().stream()
                .mapToInt(i -> i.getQuantity()).sum()));
    }

    private OrderItemPO item(Long orderId, Long skuId, Integer quantity) {
        OrderItemPO po = new OrderItemPO();
        po.setOrderId(orderId);
        po.setSkuId(skuId);
        po.setQuantity(quantity);
        return po;
    }

    private void inject(String fieldName, Object value) throws Exception {
        java.lang.reflect.Field field = OrderRepositoryImpl.class.getDeclaredField(fieldName);
        field.setAccessible(true);
        field.set(repository, value);
    }

    @Test
    void orderPageBatchLoadsFrozenDetailsByOrderId() {
        OrderPO first = new OrderPO();
        first.setId(8L);
        OrderPO second = new OrderPO();
        second.setId(6L);
        var item = item(8L, 201L, 2);
        item.setSpuName("下单时名称");
        item.setSpecDescription("颜色：蓝");
        item.setImage("blue.jpg");
        when(orderMapper.selectUserOrders(1L, "ALL", 100L, 9L, 20)).thenReturn(List.of(first, second));
        when(orderItemMapper.selectByOrderIds(List.of(8L, 6L))).thenReturn(List.of(item(6L, 202L, 1), item));

        var page = repository.findUserOrders(1L, "ALL", 100L, 9L, 20);
        var frozen = page.getFirst().getItems().getFirst();
        assertEquals("下单时名称", frozen.getSpuName());
        assertEquals("颜色：蓝", frozen.getSpecDescription());
        assertEquals("blue.jpg", frozen.getImage());
        assertEquals(202L, page.getLast().getItems().getFirst().getSkuId());
        verify(orderItemMapper, never()).selectByOrderId(anyLong());
    }
}
