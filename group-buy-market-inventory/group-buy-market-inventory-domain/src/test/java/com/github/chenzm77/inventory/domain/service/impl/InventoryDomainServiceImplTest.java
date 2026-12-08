package com.github.chenzm77.inventory.domain.service.impl;

import com.github.chenzm77.inventory.domain.activityquota.model.aggregate.ActivityQuota;
import com.github.chenzm77.inventory.domain.activityquota.repository.ActivityQuotaRepository;
import com.github.chenzm77.inventory.domain.orderinventory.model.aggregate.OrderInventory;
import com.github.chenzm77.inventory.domain.orderinventory.model.command.TryReserveCommand;
import com.github.chenzm77.inventory.domain.orderinventory.model.command.TryReserveItem;
import com.github.chenzm77.inventory.domain.orderinventory.model.entity.OrderInventoryItem;
import com.github.chenzm77.inventory.domain.orderinventory.repository.OrderInventoryItemRepository;
import com.github.chenzm77.inventory.domain.orderinventory.repository.OrderInventoryRepository;
import com.github.chenzm77.inventory.domain.stock.model.aggregate.Stock;
import com.github.chenzm77.inventory.domain.stock.repository.StockRepository;
import com.github.chenzm77.inventory.types.common.Constants;
import com.github.chenzm77.common.exception.AppException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * InventoryDomainServiceImpl 编排测试：承接重构前 InventoryApplicationServiceTccTest 的 6 个业务断言，
 * 反射注入 4 个仓储 mock。验证跨聚合 TCC 编排的行为不变：
 * fromStatus CAS 期望值、quota 失败阻断分支状态提交、空回滚墓碑、迟到 Try 拒绝、重复 Confirm no-op。
 */
@ExtendWith(MockitoExtension.class)
class InventoryDomainServiceImplTest {

    @Mock private OrderInventoryRepository orderInventoryRepository;
    @Mock private OrderInventoryItemRepository itemRepository;
    @Mock private StockRepository stockRepository;
    @Mock private ActivityQuotaRepository quotaRepository;
    private InventoryDomainServiceImpl service;

    @BeforeEach
    void setUp() throws Exception {
        service = new InventoryDomainServiceImpl();
        inject("orderInventoryRepository", orderInventoryRepository);
        inject("orderInventoryItemRepository", itemRepository);
        inject("stockRepository", stockRepository);
        inject("activityQuotaRepository", quotaRepository);
    }

    @Test
    void setSkuStockReturnsStockWithExistingCommitments() {
        Stock stock = Stock.builder().skuId(201L).totalStock(30).availableStock(21)
                .lockedStock(2).soldStock(7).build();
        when(stockRepository.findBySkuId(201L)).thenReturn(stock);

        assertSame(stock, service.setSkuStock(201L, 30));
        var steps = inOrder(stockRepository);
        steps.verify(stockRepository).setTotalStock(eq(201L), eq(30), anyLong());
        steps.verify(stockRepository).findBySkuId(201L);
    }

    @Test
    void setSkuStockRejectsTotalBelowLockedAndSoldQuantity() {
        when(stockRepository.findBySkuId(201L)).thenReturn(Stock.builder().skuId(201L)
                .totalStock(30).availableStock(21).lockedStock(2).soldStock(7).build());

        AppException error = assertThrows(AppException.class, () -> service.setSkuStock(201L, 8));
        assertEquals("库存总量不能小于已锁定和已售数量之和", error.getMessage());
    }

    @Test
    void setSkuStockRejectsInvalidInputBeforeWriting() {
        assertThrows(AppException.class, () -> service.setSkuStock(201L, -1));
        assertThrows(AppException.class, () -> service.setSkuStock(null, 20));
        verifyNoInteractions(stockRepository);
    }

    @Test
    void quotaInitializationUsesTheSameTotalOnRetryAndRejectsAChangedTotal() {
        ActivityQuota existing = ActivityQuota.builder()
                .activityId(300L).skuId(201L).totalQuota(20)
                .availableQuota(16).lockedQuota(2).usedQuota(2).build();
        when(quotaRepository.findByActivityIdAndSkuIds(300L, List.of(201L))).thenReturn(List.of(existing));

        service.initializeActivityQuotas(300L, Map.of(201L, 20));

        ArgumentCaptor<ActivityQuota> newQuota = ArgumentCaptor.forClass(ActivityQuota.class);
        verify(quotaRepository).saveIfAbsent(newQuota.capture());
        assertEquals(20, newQuota.getValue().getAvailableQuota());
        assertEquals(0, newQuota.getValue().getLockedQuota());
        assertEquals(0, newQuota.getValue().getUsedQuota());
        assertEquals(16, existing.getAvailableQuota());
        assertThrows(AppException.class, () -> service.initializeActivityQuotas(300L, Map.of(201L, 21)));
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

        verify(orderInventoryRepository).updateStatusCasVersion(10001L,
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

        verify(orderInventoryRepository).updateStatusCasVersion(10001L,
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

        TryReserveCommand command = TryReserveCommand.builder()
                .orderId(10001L).spuId(101L)
                .items(Collections.singletonList(TryReserveItem.builder()
                        .skuId(201L).quantity(2).build()))
                .build();

        assertThrows(AppException.class, () -> service.tryReserveOrderInventory(command));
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
                .orderId(10001L).activityId(300L).status(status).version(0L)
                .items(Collections.singletonList(OrderInventoryItem.builder()
                        .orderInventoryId(10001L).skuId(201L).quantity(2).build()))
                .build();
    }

    private void inject(String fieldName, Object value) throws Exception {
        java.lang.reflect.Field field = InventoryDomainServiceImpl.class.getDeclaredField(fieldName);
        field.setAccessible(true);
        field.set(service, value);
    }
}
