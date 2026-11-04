package com.github.chenzm77.inventory.trigger.rpc;

import com.github.chenzm77.inventory.api.dto.TryReserveOrderInventoryItemDTO;
import com.github.chenzm77.inventory.api.dto.TryReserveOrderInventoryRequestDTO;
import com.github.chenzm77.inventory.domain.orderinventory.model.command.TryReserveResult;
import com.github.chenzm77.inventory.domain.orderinventory.model.view.SaleableInventoryView;
import com.github.chenzm77.inventory.domain.orderinventory.model.view.StockWithQuotaView;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class InventoryRpcAssemblerTest {
    @Test
    void reserveMapsNestedItemsAndPreservesAnAbsentItemList() {
        var request = TryReserveOrderInventoryRequestDTO.builder().orderId(1L).spuId(2L).activityId(3L)
                .items(List.of(new TryReserveOrderInventoryItemDTO(4L, 5))).build();
        var command = InventoryRpcAssembler.toReserveCommand(request);
        assertEquals(1L, command.getOrderId());
        assertEquals(2L, command.getSpuId());
        assertEquals(3L, command.getActivityId());
        assertEquals(4L, command.getItems().get(0).getSkuId());
        assertEquals(5, command.getItems().get(0).getQuantity());
        assertNull(InventoryRpcAssembler.toReserveCommand(new TryReserveOrderInventoryRequestDTO()).getItems());
        var dto = InventoryRpcAssembler.toReserveResponse(
                TryReserveResult.builder().orderId(1L).status("RESERVED").build());
        assertEquals(1L, dto.getOrderId());
        assertEquals("RESERVED", dto.getStatus());
    }

    @Test
    void viewsKeepTheirStockAndQuotaFields() {
        var stock = StockWithQuotaView.builder().skuId(1L).activityId(2L)
                .totalStock(15).availableStock(10).lockedStock(2).soldStock(3)
                .totalQuota(9).availableQuota(6).lockedQuota(1).usedQuota(2).build();
        var dto = InventoryRpcAssembler.toStockResponse(stock);
        assertEquals(15, dto.getTotalStock());
        assertEquals(10, dto.getAvailableStock());
        assertEquals(2, dto.getLockedStock());
        assertEquals(3, dto.getSoldStock());
        assertEquals(9, dto.getTotalQuota());
        assertEquals(6, dto.getAvailableQuota());
        assertEquals(1, dto.getLockedQuota());
        assertEquals(2, dto.getUsedQuota());
        var views = InventoryRpcAssembler.toSaleableInventory(List.of(
                SaleableInventoryView.builder().skuId(1L).availableStock(10).build()));
        assertNull(views.get(0).getAvailableQuota());
        assertNull(InventoryRpcAssembler.toReservation(null));
    }
}
