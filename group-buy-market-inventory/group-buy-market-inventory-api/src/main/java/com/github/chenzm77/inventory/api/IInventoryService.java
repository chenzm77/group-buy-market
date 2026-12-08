package com.github.chenzm77.inventory.api;

import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.common.gateway.GatewayAccess;
import com.github.chenzm77.common.gateway.GatewayApi;
import com.github.chenzm77.common.gateway.GatewayHttpMethod;

import com.github.chenzm77.inventory.api.dto.*;

/** Inventory RPC 契约。不返回 Response<T>，业务异常通过 AppException 抛出。 */
public interface IInventoryService {

    @GatewayApi(path = "/api/admin/inventory/stock", method = GatewayHttpMethod.PUT, access = GatewayAccess.ADMIN)
    StockResponseDTO setSkuStock(SetSkuStockCommandDTO request) throws AppException;

    /** 批量查询可售库存/活动限额（商品详情页） */
    java.util.List<SaleableInventoryDTO> batchQuerySaleableInventory(java.util.List<Long> skuIds, Long activityId) throws AppException;

    /** 批量初始化 SKU 活动额度，重复提交同一额度幂等。 */
    void initializeActivityQuotas(Long activityId, java.util.Map<Long, Integer> quotas) throws AppException;

    // ===== TCC 创建链路（orderId 幂等） =====
    /** 按 orderId 原子预留多 SKU 库存；无同步 Confirm/Cancel，走 MQ 决策事件 */
    TryReserveOrderInventoryResponseDTO tryReserveOrderInventory(TryReserveOrderInventoryRequestDTO request) throws AppException;

    /** 对账只读查询（读取 Order 决策用） */
    InventoryReservationDTO queryOrderInventoryReservation(Long orderId) throws AppException;

    /** 只读库存查询，不参与创建订单写链路。 */
    StockResponseDTO queryStock(QueryStockRequestDTO request) throws AppException;
}
