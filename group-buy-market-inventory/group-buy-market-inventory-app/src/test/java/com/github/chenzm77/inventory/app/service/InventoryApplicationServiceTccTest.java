package com.github.chenzm77.inventory.app.service;

import com.github.chenzm77.inventory.api.dto.QueryStockRequestDTO;
import com.github.chenzm77.inventory.api.dto.SaleableInventoryDTO;
import com.github.chenzm77.inventory.api.dto.StockResponseDTO;
import com.github.chenzm77.inventory.api.dto.TryReserveOrderInventoryItemDTO;
import com.github.chenzm77.inventory.api.dto.TryReserveOrderInventoryRequestDTO;
import com.github.chenzm77.inventory.api.dto.TryReserveOrderInventoryResponseDTO;
import com.github.chenzm77.inventory.app.acl.OrderCreationDecisionProvider;
import com.github.chenzm77.inventory.app.integration.inbound.event.OrderCreationAbortedEventMessage;
import com.github.chenzm77.inventory.app.integration.inbound.event.OrderCreationCommittedEventMessage;
import com.github.chenzm77.inventory.domain.orderinventory.model.aggregate.OrderInventory;
import com.github.chenzm77.inventory.domain.activityquota.model.aggregate.ActivityQuota;
import com.github.chenzm77.inventory.domain.activityquota.repository.ActivityQuotaRepository;
import com.github.chenzm77.inventory.domain.orderinventory.model.entity.OrderInventoryItem;
import com.github.chenzm77.inventory.domain.orderinventory.repository.OrderInventoryRepository;
import com.github.chenzm77.inventory.domain.service.InventoryDomainService;
import com.github.chenzm77.inventory.domain.stock.model.aggregate.Stock;
import com.github.chenzm77.inventory.domain.stock.repository.StockRepository;
import com.github.chenzm77.inventory.types.common.Constants;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** 验证库存用例的请求转换、查询结果和对账决策。 */
@ExtendWith(MockitoExtension.class)
class InventoryApplicationServiceTccTest {

    @Mock private InventoryDomainService inventoryDomainService;
    @Mock private OrderCreationDecisionProvider orderCreationDecisionProvider;
    @Mock private StockRepository stockRepository;
    @Mock private ActivityQuotaRepository activityQuotaRepository;
    @Mock private OrderInventoryRepository orderInventoryRepository;
    private InventoryApplicationService service;

    @BeforeEach
    void setUp() throws Exception {
        service = new InventoryApplicationService();
        inject("stockRepository", stockRepository);
        inject("activityQuotaRepository", activityQuotaRepository);
        inject("orderInventoryRepository", orderInventoryRepository);
        inject("inventoryDomainService", inventoryDomainService);
        inject("orderCreationDecisionProvider", orderCreationDecisionProvider);
    }

    @Test
    void tryReservePassesOrderItemsAndReturnsReservationStatus() {
        TryReserveOrderInventoryRequestDTO request = TryReserveOrderInventoryRequestDTO.builder()
                .orderId(10001L).spuId(101L).activityId(300L)
                .items(Collections.singletonList(TryReserveOrderInventoryItemDTO.builder()
                        .skuId(201L).quantity(2).build()))
                .build();
        var items = List.of(OrderInventoryItem.builder().orderInventoryId(10001L).skuId(201L).quantity(2).build());
        when(inventoryDomainService.tryReserveOrderInventory(10001L, 101L, 300L, items))
                .thenReturn(Constants.OrderInventoryStatus.RESERVED);

        TryReserveOrderInventoryResponseDTO response = service.tryReserveOrderInventory(request);
        assertEquals(Long.valueOf(10001L), response.getOrderId());
        assertEquals(Constants.OrderInventoryStatus.RESERVED, response.getStatus());
    }

    @Test
    void confirmAndCancelDelegateTransparently() {
        service.confirmOrderCreation(OrderCreationCommittedEventMessage.builder().orderId(10001L).build());
        verify(inventoryDomainService).confirmOrderCreation(10001L);

        service.cancelOrderCreation(OrderCreationAbortedEventMessage.builder().orderId(10001L).build());
        verify(inventoryDomainService).cancelOrderCreation(10001L);
    }

    @Test
    void batchQueryReturnsStockAndOptionalQuotaInRequestedOrder() {
        when(stockRepository.findBySkuIds(List.of(201L, 202L))).thenReturn(List.of(
                Stock.builder().skuId(202L).availableStock(5).lockedStock(0).soldStock(0).build(),
                Stock.builder().skuId(201L).availableStock(10).lockedStock(2).soldStock(3).build()));
        when(activityQuotaRepository.findByActivityIdAndSkuIds(300L, List.of(201L, 202L))).thenReturn(List.of(
                ActivityQuota.builder().skuId(201L).activityId(300L).availableQuota(8).lockedQuota(1).usedQuota(1).build()));

        List<SaleableInventoryDTO> dtos = service.batchQuerySaleableInventory(Arrays.asList(201L, 202L), 300L);

        assertEquals(2, dtos.size());
        SaleableInventoryDTO d0 = dtos.get(0);
        assertEquals(Long.valueOf(201L), d0.getSkuId());
        assertEquals(Integer.valueOf(10), d0.getAvailableStock());
        assertEquals(Integer.valueOf(2), d0.getLockedStock());
        assertEquals(Integer.valueOf(3), d0.getSoldStock());
        assertEquals(Long.valueOf(300L), d0.getActivityId());
        assertEquals(Integer.valueOf(8), d0.getAvailableQuota());
        assertNull(dtos.get(1).getAvailableQuota());
    }

    @Test
    void queryStockIncludesStockAndActivityTotals() {
        when(inventoryDomainService.getStock(201L)).thenReturn(Stock.builder()
                .skuId(201L).totalStock(15).availableStock(10).lockedStock(2).soldStock(3).build());
        when(activityQuotaRepository.findByActivityIdAndSkuId(300L, 201L)).thenReturn(ActivityQuota.builder()
                .activityId(300L).totalQuota(10).availableQuota(8).lockedQuota(1).usedQuota(1).build());

        StockResponseDTO dto = service.queryStock(new QueryStockRequestDTO(201L, 300L));

        assertEquals(Long.valueOf(201L), dto.getSkuId());
        assertEquals(Integer.valueOf(15), dto.getTotalStock());
        assertEquals(Integer.valueOf(10), dto.getAvailableStock());
        assertEquals(Integer.valueOf(2), dto.getLockedStock());
        assertEquals(Integer.valueOf(3), dto.getSoldStock());
        assertEquals(Long.valueOf(300L), dto.getActivityId());
        assertEquals(Integer.valueOf(10), dto.getTotalQuota());
        assertEquals(Integer.valueOf(8), dto.getAvailableQuota());
    }

    @Test
    void reconcileDispatchesConfirmOrCancelByDecision() {
        OrderInventory committed = OrderInventory.builder().orderId(10001L).status(Constants.OrderInventoryStatus.RESERVED).build();
        OrderInventory aborted = OrderInventory.builder().orderId(10002L).status(Constants.OrderInventoryStatus.RESERVED).build();
        OrderInventory trying = OrderInventory.builder().orderId(10003L).status(Constants.OrderInventoryStatus.RESERVED).build();
        when(orderInventoryRepository.findReservedForReconcile(anyLong(), isNull(), isNull(), eq(100)))
                .thenReturn(Arrays.asList(committed, aborted, trying));
        when(orderCreationDecisionProvider.query(10001L))
                .thenReturn(decision(true, "COMMITTED"));
        when(orderCreationDecisionProvider.query(10002L))
                .thenReturn(decision(true, "ABORTED"));
        when(orderCreationDecisionProvider.query(10003L))
                .thenReturn(decision(true, "TRYING"));

        service.reconcileReservedOrders(0L, null, 100);

        verify(inventoryDomainService).confirmOrderCreation(10001L);
        verify(inventoryDomainService).cancelOrderCreation(10002L);
        verify(inventoryDomainService, never()).confirmOrderCreation(10003L);
        verify(inventoryDomainService, never()).cancelOrderCreation(10003L);
    }

    @Test
    void reconcileKeepsReservedWhenDecisionNotFound() {
        OrderInventory reserved = OrderInventory.builder().orderId(10001L).status(Constants.OrderInventoryStatus.RESERVED).build();
        when(orderInventoryRepository.findReservedForReconcile(anyLong(), isNull(), isNull(), eq(100)))
                .thenReturn(Collections.singletonList(reserved));
        when(orderCreationDecisionProvider.query(10001L))
                .thenReturn(decision(false, null));

        service.reconcileReservedOrders(0L, null, 100);

        verify(inventoryDomainService, never()).confirmOrderCreation(anyLong());
        verify(inventoryDomainService, never()).cancelOrderCreation(anyLong());
    }

    @Test
    void reconcileKeepsReservedWhenAclThrows() {
        OrderInventory reserved = OrderInventory.builder().orderId(10001L).status(Constants.OrderInventoryStatus.RESERVED).build();
        when(orderInventoryRepository.findReservedForReconcile(anyLong(), isNull(), isNull(), eq(100)))
                .thenReturn(Collections.singletonList(reserved));
        when(orderCreationDecisionProvider.query(10001L))
                .thenThrow(new RuntimeException("rpc timeout"));

        service.reconcileReservedOrders(0L, null, 100);

        verify(inventoryDomainService, never()).confirmOrderCreation(anyLong());
        verify(inventoryDomainService, never()).cancelOrderCreation(anyLong());
    }

    @Test
    void reconciliationPassesAnUnresolvedFullPageAndWrapsAfterLastPage() {
        OrderInventory first = OrderInventory.builder().orderId(11L).createTime(20L).build();
        OrderInventory second = OrderInventory.builder().orderId(12L).createTime(20L).build();
        ReservationScanCursor cursor = new ReservationScanCursor(20L, 11L);
        ReservationScanCursor last = new ReservationScanCursor(20L, 12L);
        when(orderInventoryRepository.findReservedForReconcile(60L, null, null, 1)).thenReturn(List.of(first));
        when(orderInventoryRepository.findReservedForReconcile(60L, 20L, 11L, 1)).thenReturn(List.of(second));
        when(orderInventoryRepository.findReservedForReconcile(60L, 20L, 12L, 1)).thenReturn(List.of());
        when(orderCreationDecisionProvider.query(11L)).thenReturn(decision(true, "TRYING"));
        when(orderCreationDecisionProvider.query(12L)).thenReturn(decision(true, "ABORTED"));

        assertEquals(cursor, service.reconcileReservedOrders(60L, null, 1));
        assertEquals(last, service.reconcileReservedOrders(60L, cursor, 1));
        assertNull(service.reconcileReservedOrders(60L, last, 1));
        verify(inventoryDomainService).cancelOrderCreation(12L);
    }

    private OrderCreationDecisionProvider.OrderCreationDecision decision(boolean found, String status) {
        return new OrderCreationDecisionProvider.OrderCreationDecision(found, status, null, null);
    }

    private void inject(String fieldName, Object value) throws Exception {
        java.lang.reflect.Field field = InventoryApplicationService.class.getDeclaredField(fieldName);
        field.setAccessible(true);
        field.set(service, value);
    }
}
