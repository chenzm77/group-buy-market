package com.github.chenzm77.inventory.trigger.rpc;

import com.github.chenzm77.inventory.api.dto.InventoryReservationDTO;
import com.github.chenzm77.inventory.api.dto.SaleableInventoryDTO;
import com.github.chenzm77.inventory.api.dto.StockResponseDTO;
import com.github.chenzm77.inventory.api.dto.TryReserveOrderInventoryRequestDTO;
import com.github.chenzm77.inventory.api.dto.TryReserveOrderInventoryResponseDTO;
import com.github.chenzm77.inventory.domain.orderinventory.model.aggregate.OrderInventory;
import com.github.chenzm77.inventory.domain.orderinventory.model.command.TryReserveCommand;
import com.github.chenzm77.inventory.domain.orderinventory.model.command.TryReserveItem;
import com.github.chenzm77.inventory.domain.orderinventory.model.command.TryReserveResult;
import com.github.chenzm77.inventory.domain.orderinventory.model.view.SaleableInventoryView;
import com.github.chenzm77.inventory.domain.orderinventory.model.view.StockWithQuotaView;

import java.util.List;
import java.util.stream.Collectors;

/** RPC 契约与内部模型的显式适配；只转换数据，不承接事务或业务规则。 */
final class InventoryRpcAssembler {

    private InventoryRpcAssembler() {
    }

    static List<SaleableInventoryDTO> toSaleableInventory(List<SaleableInventoryView> views) {
        return views.stream().map(InventoryRpcAssembler::toSaleableInventoryDTO).collect(Collectors.toList());
    }

    static SaleableInventoryDTO toSaleableInventoryDTO(SaleableInventoryView v) {
        return SaleableInventoryDTO.builder()
                .skuId(v.getSkuId())
                .availableStock(v.getAvailableStock())
                .lockedStock(v.getLockedStock())
                .soldStock(v.getSoldStock())
                .activityId(v.getActivityId())
                .availableQuota(v.getAvailableQuota())
                .lockedQuota(v.getLockedQuota())
                .usedQuota(v.getUsedQuota())
                .build();
    }

    static StockResponseDTO toStockResponse(StockWithQuotaView view) {
        return StockResponseDTO.builder()
                .skuId(view.getSkuId())
                .totalStock(view.getTotalStock())
                .availableStock(view.getAvailableStock())
                .lockedStock(view.getLockedStock())
                .soldStock(view.getSoldStock())
                .activityId(view.getActivityId())
                .totalQuota(view.getTotalQuota())
                .availableQuota(view.getAvailableQuota())
                .lockedQuota(view.getLockedQuota())
                .usedQuota(view.getUsedQuota())
                .build();
    }

    static TryReserveCommand toReserveCommand(TryReserveOrderInventoryRequestDTO request) {
        return TryReserveCommand.builder()
                .orderId(request.getOrderId())
                .spuId(request.getSpuId())
                .activityId(request.getActivityId())
                .items(request.getItems() == null ? null : request.getItems().stream()
                        .map(i -> TryReserveItem.builder()
                                .skuId(i.getSkuId()).quantity(i.getQuantity()).build())
                        .collect(Collectors.toList()))
                .build();
    }

    static TryReserveOrderInventoryResponseDTO toReserveResponse(TryReserveResult result) {
        return TryReserveOrderInventoryResponseDTO.builder()
                .orderId(result.getOrderId()).status(result.getStatus()).build();
    }

    static InventoryReservationDTO toReservation(OrderInventory oi) {
        if (oi == null) return null;
        return InventoryReservationDTO.builder()
                .requestId(oi.getRequestId()).orderId(oi.getOrderId())
                .activityId(oi.getActivityId()).status(oi.getStatus()).build();
    }
}

