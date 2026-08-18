package com.github.chenzm77.inventory.app.service;

import com.github.chenzm77.inventory.api.dto.TryReserveOrderInventoryItemDTO;
import com.github.chenzm77.inventory.api.dto.TryReserveOrderInventoryRequestDTO;
import com.github.chenzm77.inventory.domain.activityquota.repository.ActivityQuotaRepository;
import com.github.chenzm77.inventory.domain.orderinventory.model.aggregate.OrderInventory;
import com.github.chenzm77.inventory.domain.orderinventory.model.entity.OrderInventoryItem;
import com.github.chenzm77.inventory.domain.orderinventory.repository.OrderInventoryItemRepository;
import com.github.chenzm77.inventory.domain.orderinventory.repository.OrderInventoryRepository;
import com.github.chenzm77.inventory.domain.stock.repository.StockRepository;
import com.github.chenzm77.inventory.types.common.Constants;
import com.github.chenzm77.inventory.types.exception.AppException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Collections;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class InventoryApplicationServiceTccTest {

    @Mock private OrderInventoryRepository orderInventoryRepository;
    @Mock private OrderInventoryItemRepository itemRepository;
    @Mock private StockRepository stockRepository;
    @Mock private ActivityQuotaRepository quotaRepository;
    private InventoryApplicationService service;

    @BeforeEach
    void setUp() throws Exception {
        service = new InventoryApplicationService();
        inject("orderInventoryRepository", orderInventoryRepository);
        inject("orderInventoryItemRepository", itemRepository);
        inject("stockRepository", stockRepository);
        inject("activityQuotaRepository", quotaRepository);
    }

    @Test
    void soldUsesPreTransitionStatusAsCasExpectation() {
        OrderInventory inventory = inventory(Constants.OrderInventoryStatus.ORDER_CONFIRMED);
        when(orderInventoryRepository.findByOrderIdForUpdate(10001L)).thenReturn(inventory);
        when(stockRepository.confirmStock(201L, 2)).thenReturn(1);
        when(quotaRepository.confirmQuota(300L, 201L, 2)).thenReturn(1);
        when(orderInventoryRepository.updateStatusCasVersion(anyLong(), anyString(), anyString(), anyLong()))
                .thenReturn(1);

        service.markOrderInventorySold(10001L);

        verify(orderInventoryRepository).updateStatusCasVersion(77L,
                Constants.OrderInventoryStatus.ORDER_CONFIRMED,
                Constants.OrderInventoryStatus.SOLD, 0L);
    }

    @Test
    void releaseUsesPreTransitionStatusAndChecksQuota() {
        OrderInventory inventory = inventory(Constants.OrderInventoryStatus.RESERVED);
        when(orderInventoryRepository.findByOrderIdForUpdate(10001L)).thenReturn(inventory);
        when(stockRepository.releaseStock(201L, 2)).thenReturn(1);
        when(quotaRepository.releaseQuota(300L, 201L, 2)).thenReturn(1);
        when(orderInventoryRepository.updateStatusCasVersion(anyLong(), anyString(), anyString(), anyLong()))
                .thenReturn(1);

        service.releaseOrderInventory(10001L, "CANCEL");

        verify(orderInventoryRepository).updateStatusCasVersion(77L,
                Constants.OrderInventoryStatus.RESERVED,
                Constants.OrderInventoryStatus.RELEASED, 0L);
    }

    @Test
    void quotaFailurePreventsBranchStatusCommit() {
        OrderInventory inventory = inventory(Constants.OrderInventoryStatus.ORDER_CONFIRMED);
        when(orderInventoryRepository.findByOrderIdForUpdate(10001L)).thenReturn(inventory);
        when(stockRepository.confirmStock(201L, 2)).thenReturn(1);
        when(quotaRepository.confirmQuota(300L, 201L, 2)).thenReturn(0);

        assertThrows(AppException.class, () -> service.markOrderInventorySold(10001L));
        verify(orderInventoryRepository, never()).updateStatusCasVersion(anyLong(), anyString(), anyString(), anyLong());
    }

    @Test
    void emptyRollbackCreatesCancelledTombstone() {
        when(orderInventoryRepository.findByOrderIdForUpdate(10001L)).thenReturn(null);

        service.cancelOrderCreation(10001L);

        ArgumentCaptor<OrderInventory> captor = ArgumentCaptor.forClass(OrderInventory.class);
        verify(orderInventoryRepository).save(captor.capture());
        assertEquals(Constants.OrderInventoryStatus.CREATION_CANCELLED, captor.getValue().getStatus());
        assertEquals(Long.valueOf(10001L), captor.getValue().getOrderId());
    }

    @Test
    void lateTryAfterEmptyRollbackIsRejectedWithoutTouchingStock() {
        OrderInventory tombstone = OrderInventory.createCancelledTombstone(10001L, "ABORTED");
        when(orderInventoryRepository.findByOrderIdForUpdate(10001L)).thenReturn(tombstone);

        TryReserveOrderInventoryRequestDTO request = TryReserveOrderInventoryRequestDTO.builder()
                .orderId(10001L).spuId(101L)
                .items(Collections.singletonList(TryReserveOrderInventoryItemDTO.builder()
                        .skuId(201L).quantity(2).build()))
                .build();

        assertThrows(AppException.class, () -> service.tryReserveOrderInventory(request));
        verifyNoInteractions(stockRepository, quotaRepository, itemRepository);
    }

    @Test
    void duplicateConfirmIsNoOpAndDoesNotRepeatResourceMutation() {
        when(orderInventoryRepository.findByOrderIdForUpdate(10001L))
                .thenReturn(inventory(Constants.OrderInventoryStatus.ORDER_CONFIRMED));

        service.confirmOrderCreation(10001L);

        verify(orderInventoryRepository, never())
                .updateStatusCasVersion(anyLong(), anyString(), anyString(), anyLong());
        verifyNoInteractions(stockRepository, quotaRepository);
    }

    private OrderInventory inventory(String status) {
        return OrderInventory.builder()
                .id(77L).orderId(10001L).activityId(300L).status(status).version(0L)
                .items(Collections.singletonList(OrderInventoryItem.builder()
                        .orderInventoryId(77L).skuId(201L).quantity(2).build()))
                .build();
    }

    private void inject(String fieldName, Object value) throws Exception {
        java.lang.reflect.Field field = InventoryApplicationService.class.getDeclaredField(fieldName);
        field.setAccessible(true);
        field.set(service, value);
    }
}
