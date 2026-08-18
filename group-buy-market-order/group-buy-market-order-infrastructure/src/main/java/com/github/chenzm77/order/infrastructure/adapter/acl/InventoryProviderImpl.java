package com.github.chenzm77.order.infrastructure.adapter.acl;

import com.github.chenzm77.inventory.api.IInventoryService;
import com.github.chenzm77.inventory.api.dto.QueryStockRequestDTO;
import com.github.chenzm77.inventory.api.dto.StockResponseDTO;
import com.github.chenzm77.order.domain.acl.InventoryProvider;
import com.github.chenzm77.order.app.process.exception.OrderCreationBusinessException;
import com.github.chenzm77.order.types.enums.ResponseCode;
import com.github.chenzm77.order.types.exception.AppException;
import org.apache.dubbo.config.annotation.DubboReference;
import org.springframework.stereotype.Component;

@Component
public class InventoryProviderImpl implements InventoryProvider {

    @DubboReference(version = "1.0.0", check = false, timeout = 3000, retries = 1)
    private IInventoryService inventoryService;

    @Override
    public InventoryTryResult tryReserveOrderInventory(Long orderId, Long spuId, Long activityId,
                                                       java.util.List<InventoryItem> items) {
        java.util.List<com.github.chenzm77.inventory.api.dto.TryReserveOrderInventoryItemDTO> dtoItems =
                new java.util.ArrayList<>();
        for (InventoryItem item : items) {
            dtoItems.add(com.github.chenzm77.inventory.api.dto.TryReserveOrderInventoryItemDTO.builder()
                    .skuId(item.getSkuId()).quantity(item.getQuantity()).build());
        }
        com.github.chenzm77.inventory.api.dto.TryReserveOrderInventoryResponseDTO resp;
        try {
            resp = inventoryService.tryReserveOrderInventory(
                        com.github.chenzm77.inventory.api.dto.TryReserveOrderInventoryRequestDTO.builder()
                                .orderId(orderId).spuId(spuId).activityId(activityId).items(dtoItems).build());
        } catch (com.github.chenzm77.inventory.types.exception.AppException e) {
            throw translate(e);
        }
        return InventoryTryResult.builder().orderId(resp.getOrderId()).status(resp.getStatus()).build();
    }

    @Override
    public StockInfo queryStock(Long skuId, Long activityId) {
        StockResponseDTO d = inventoryService.queryStock(
                QueryStockRequestDTO.builder().skuId(skuId).activityId(activityId).build());
        return StockInfo.builder()
                .availableStock(d.getAvailableStock())
                .availableQuota(d.getAvailableQuota())
                .build();
    }

    /** 将下游私有错误码翻译成 Order 创建用例能够稳定分类的语义。 */
    private AppException translate(com.github.chenzm77.inventory.types.exception.AppException e) {
        String code = e.getCode();
        if (com.github.chenzm77.inventory.types.enums.ResponseCode.STOCK_INSUFFICIENT.getCode().equals(code)) {
            code = ResponseCode.STOCK_INSUFFICIENT.getCode();
        } else if (com.github.chenzm77.inventory.types.enums.ResponseCode.QUOTA_INSUFFICIENT.getCode().equals(code)) {
            code = ResponseCode.QUOTA_INSUFFICIENT.getCode();
        } else if (com.github.chenzm77.inventory.types.enums.ResponseCode.INVENTORY_RESERVATION_CONFLICT
                .getCode().equals(code)) {
            code = "INVENTORY_RESERVATION_CONFLICT";
        } else if (com.github.chenzm77.inventory.types.enums.ResponseCode.INVALID_PARAMETER.getCode().equals(code)) {
            code = ResponseCode.INVALID_PARAMETER.getCode();
        }
        if (ResponseCode.STOCK_INSUFFICIENT.getCode().equals(code)
                || ResponseCode.QUOTA_INSUFFICIENT.getCode().equals(code)
                || "INVENTORY_RESERVATION_CONFLICT".equals(code)
                || ResponseCode.INVALID_PARAMETER.getCode().equals(code)) {
            return new OrderCreationBusinessException(code, e.getMessage());
        }
        return new AppException(code, e.getMessage());
    }
}
