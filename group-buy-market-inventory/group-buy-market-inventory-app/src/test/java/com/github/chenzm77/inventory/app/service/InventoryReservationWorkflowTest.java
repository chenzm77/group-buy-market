package com.github.chenzm77.inventory.app.service;

import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.inventory.api.dto.SetSkuStockCommandDTO;
import com.github.chenzm77.inventory.api.dto.TryReserveOrderInventoryItemDTO;
import com.github.chenzm77.inventory.api.dto.TryReserveOrderInventoryRequestDTO;
import com.github.chenzm77.inventory.app.acl.OrderCreationDecisionProvider;
import com.github.chenzm77.inventory.app.integration.inbound.command.MarkOrderInventorySoldCommandMessage;
import com.github.chenzm77.inventory.app.integration.inbound.command.ReleaseOrderInventoryCommandMessage;
import com.github.chenzm77.inventory.app.integration.inbound.event.OrderCreationAbortedEventMessage;
import com.github.chenzm77.inventory.app.integration.inbound.event.OrderCreationCommittedEventMessage;
import com.github.chenzm77.inventory.domain.activityquota.model.aggregate.ActivityQuota;
import com.github.chenzm77.inventory.domain.activityquota.repository.ActivityQuotaRepository;
import com.github.chenzm77.inventory.domain.orderinventory.model.aggregate.OrderInventory;
import com.github.chenzm77.inventory.domain.orderinventory.model.entity.OrderInventoryItem;
import com.github.chenzm77.inventory.domain.orderinventory.repository.OrderInventoryItemRepository;
import com.github.chenzm77.inventory.domain.orderinventory.repository.OrderInventoryRepository;
import com.github.chenzm77.inventory.domain.stock.model.aggregate.Stock;
import com.github.chenzm77.inventory.domain.stock.repository.StockRepository;
import com.github.chenzm77.inventory.domain.stock.service.StockDomainService;
import com.github.chenzm77.inventory.types.common.Constants;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.DuplicateKeyException;
import java.sql.SQLException;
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

/** 验证库存用例对事务操作和仓储的编排。 */
@ExtendWith(MockitoExtension.class)
class InventoryReservationWorkflowTest {

    @Mock private OrderInventoryRepository orderInventoryRepository;
    @Mock private OrderInventoryItemRepository itemRepository;
    @Mock private StockRepository stockRepository;
    @Mock private ActivityQuotaRepository quotaRepository;
    @Mock private OrderCreationDecisionProvider orderCreationDecisionProvider;
    private InventoryApplicationService service;

    @BeforeEach
    void setUp() {
        var reservationTransactions = new InventoryReservationTransactions(
                orderInventoryRepository, itemRepository, stockRepository, quotaRepository);
        service = new InventoryApplicationService(new StockDomainService(stockRepository), reservationTransactions,
                orderCreationDecisionProvider, stockRepository, quotaRepository, orderInventoryRepository);
    }

    @Test
    void setSkuStockReturnsStockWithExistingCommitments() {
        Stock stock = Stock.builder().skuId(201L).totalStock(30).availableStock(21)
                .lockedStock(2).soldStock(7).build();
        when(stockRepository.findBySkuId(201L)).thenReturn(stock);

        assertEquals(21, service.setSkuStock(new SetSkuStockCommandDTO(201L, 30)).getAvailableStock());
        var steps = inOrder(stockRepository);
        steps.verify(stockRepository).setTotalStock(eq(201L), eq(30), anyLong());
        steps.verify(stockRepository).findBySkuId(201L);
    }

    @Test
    void setSkuStockRejectsTotalBelowLockedAndSoldQuantity() {
        when(stockRepository.findBySkuId(201L)).thenReturn(Stock.builder().skuId(201L)
                .totalStock(30).availableStock(21).lockedStock(2).soldStock(7).build());

        AppException error = assertThrows(AppException.class, () -> service.setSkuStock(new SetSkuStockCommandDTO(201L, 8)));
        assertEquals("库存总量不能小于冻结、已售和不可售数量之和", error.getMessage());
    }

    @Test
    void setSkuStockRejectsInvalidInputBeforeWriting() {
        assertThrows(AppException.class, () -> service.setSkuStock(new SetSkuStockCommandDTO(201L, -1)));
        assertThrows(AppException.class, () -> service.setSkuStock(new SetSkuStockCommandDTO(null, 20)));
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
        when(orderInventoryRepository.updateStatus(any(), anyString()))
                .thenReturn(1);

        service.markOrderInventorySold(MarkOrderInventorySoldCommandMessage.builder().orderId(10001L).build());

        verify(orderInventoryRepository).updateStatus(inventory, Constants.OrderInventoryStatus.ORDER_CONFIRMED);
        assertEquals(Constants.OrderInventoryStatus.SOLD, inventory.getStatus());
    }

    @Test
    void releaseUsesPreTransitionStatusAndChecksQuota() {
        OrderInventory inventory = inventory(Constants.OrderInventoryStatus.RESERVED);
        when(orderInventoryRepository.findByOrderIdForUpdate(10001L)).thenReturn(inventory);
        when(stockRepository.releaseStock(201L, 2)).thenReturn(1);
        when(quotaRepository.releaseQuota(300L, 201L, 2)).thenReturn(1);
        when(orderInventoryRepository.updateStatus(any(), anyString()))
                .thenReturn(1);

        service.releaseOrderInventory(ReleaseOrderInventoryCommandMessage.builder().orderId(10001L).reason("CANCEL").build());

        verify(orderInventoryRepository).updateStatus(inventory, Constants.OrderInventoryStatus.RESERVED);
        assertEquals(Constants.OrderInventoryStatus.RELEASED, inventory.getStatus());
    }

    @Test
    void quotaFailurePreventsBranchStatusCommit() {
        OrderInventory inventory = inventory(Constants.OrderInventoryStatus.ORDER_CONFIRMED);
        when(orderInventoryRepository.findByOrderIdForUpdate(10001L)).thenReturn(inventory);
        when(stockRepository.confirmStock(201L, 2)).thenReturn(1);
        when(quotaRepository.confirmQuota(300L, 201L, 2)).thenReturn(0);

        assertThrows(AppException.class, () -> service.markOrderInventorySold(MarkOrderInventorySoldCommandMessage.builder().orderId(10001L).build()));
        verify(orderInventoryRepository, never()).updateStatus(any(), anyString());
    }

    @Test
    void emptyRollbackCreatesCancelledTombstone() {

        service.cancelOrderCreation(OrderCreationAbortedEventMessage.builder().orderId(10001L).build());

        ArgumentCaptor<OrderInventory> captor = ArgumentCaptor.forClass(OrderInventory.class);
        verify(orderInventoryRepository).save(captor.capture());
        assertEquals(Constants.OrderInventoryStatus.CREATION_CANCELLED, captor.getValue().getStatus());
        assertEquals(Long.valueOf(10001L), captor.getValue().getOrderId());
    }

    @Test
    void lateTryAfterEmptyRollbackIsRejectedWithoutTouchingStock() {
        OrderInventory tombstone = OrderInventory.createCancelledTombstone(10001L, "ABORTED");
        doThrow(new DuplicateKeyException("orderId")).when(orderInventoryRepository).save(any());
        when(orderInventoryRepository.findByOrderIdForUpdate(10001L)).thenReturn(tombstone);

        assertThrows(AppException.class, () -> service.tryReserveOrderInventory(request()));
        verifyNoInteractions(stockRepository, quotaRepository, itemRepository);
    }

    @Test
    void duplicateConfirmIsNoOpAndDoesNotRepeatResourceMutation() {
        when(orderInventoryRepository.findByOrderIdForUpdate(10001L))
                .thenReturn(inventory(Constants.OrderInventoryStatus.ORDER_CONFIRMED));

        service.confirmOrderCreation(OrderCreationCommittedEventMessage.builder().orderId(10001L).build());

        verify(orderInventoryRepository, never())
                .updateStatus(any(), anyString());
        verifyNoInteractions(stockRepository, quotaRepository);
    }

    @Test
    void transientDeadlockRestartsTheEntireReservation() {
        var deadlock = new CannotAcquireLockException("deadlock", new SQLException("deadlock", "40001", 1213));
        when(stockRepository.lockStock(201L, 2)).thenThrow(deadlock).thenReturn(1);

        assertEquals("RESERVED", service.tryReserveOrderInventory(request()).getStatus());
        verify(orderInventoryRepository, times(2)).save(any());
        verify(itemRepository).saveAll(anyList());
    }

    @Test
    void duplicateItemIsAnErrorAndNeverResolvesAsAnExistingOrder() {
        when(stockRepository.lockStock(201L, 2)).thenReturn(1);
        doThrow(new DuplicateKeyException("item")).when(itemRepository).saveAll(anyList());

        assertThrows(DuplicateKeyException.class, () -> service.tryReserveOrderInventory(request()));
        verify(orderInventoryRepository, never()).findByOrderIdForUpdate(anyLong());
    }

    private OrderInventory inventory(String status) {
        return OrderInventory.builder()
                .orderId(10001L).activityId(300L).status(status).version(0L)
                .items(Collections.singletonList(OrderInventoryItem.builder()
                        .orderInventoryId(10001L).skuId(201L).quantity(2).build()))
                .build();
    }

    private TryReserveOrderInventoryRequestDTO request() {
        return TryReserveOrderInventoryRequestDTO.builder().orderId(10001L).spuId(101L)
                .items(List.of(TryReserveOrderInventoryItemDTO.builder().skuId(201L).quantity(2).build()))
                .build();
    }
}
