package com.github.chenzm77.inventory.api;

import com.github.chenzm77.inventory.api.dto.*;

/** Inventory RPC 契约。不返回 Response<T>，业务异常通过 AppException 抛出。 */
public interface IInventoryService {

    // ===== v2.1 对称预留接口 =====
    /** 批量查询可售库存/活动限额（商品详情页） */
    java.util.List<SaleableInventoryDTO> batchQuerySaleableInventory(java.util.List<Long> skuIds, Long activityId);

    ReserveInventoryResponseDTO reserveInventory(ReserveInventoryRequestDTO request);

    void bindOrderInventory(BindOrderInventoryRequestDTO request);

    void cancelInventoryReservation(CancelInventoryReservationRequestDTO request);

    InventoryReservationDTO queryInventoryReservation(QueryInventoryReservationRequestDTO request);

    // ===== 旧接口（可委托新接口，迁移后废弃） =====
    LockInventoryResponseDTO lockInventory(LockInventoryCommandDTO request);

    void markDeductionSuccess(MarkDeductionSuccessCommandDTO request);

    StockResponseDTO queryStock(QueryStockRequestDTO request);
}
