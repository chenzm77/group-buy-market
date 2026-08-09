package com.github.chenzm77.inventory.app.service;

import com.github.chenzm77.inventory.api.dto.*;
import com.github.chenzm77.inventory.domain.activityquota.model.aggregate.ActivityQuota;
import com.github.chenzm77.inventory.domain.activityquota.repository.ActivityQuotaRepository;
import com.github.chenzm77.inventory.domain.orderinventory.model.aggregate.OrderInventory;
import com.github.chenzm77.inventory.domain.stock.model.aggregate.Stock;
import com.github.chenzm77.inventory.domain.stock.repository.StockRepository;
import com.github.chenzm77.inventory.domain.service.StockDomainService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;

@Service
public class InventoryApplicationService {

    @Resource
    private StockDomainService stockDomainService;

    @Resource
    private StockRepository stockRepository;

    @Resource
    private ActivityQuotaRepository activityQuotaRepository;

    // ===== v2.1 对称预留接口 =====

    @Transactional
    public ReserveInventoryResponseDTO reserveInventory(ReserveInventoryRequestDTO request) {
        OrderInventory oi = stockDomainService.lockInventory(
                request.getRequestId(), request.getSkuId(), request.getActivityId(), request.getQuantity());
        return ReserveInventoryResponseDTO.builder()
                .requestId(oi.getRequestId())
                .orderInventoryId(oi.getId())
                .status(oi.getStatus())
                .build();
    }

    @Transactional
    public void bindOrderInventory(BindOrderInventoryRequestDTO request) {
        stockDomainService.bindOrderInventory(request.getRequestId(), request.getOrderId());
    }

    @Transactional
    public void cancelInventoryReservation(CancelInventoryReservationRequestDTO request) {
        stockDomainService.cancelReservation(request.getRequestId(), request.getReason());
    }

    public InventoryReservationDTO queryInventoryReservation(QueryInventoryReservationRequestDTO request) {
        OrderInventory oi = stockDomainService.getOrderInventory(request.getRequestId());
        if (oi == null) {
            return null;
        }
        return InventoryReservationDTO.builder()
                .requestId(oi.getRequestId()).orderId(oi.getOrderId())
                .skuId(oi.getSkuId()).activityId(oi.getActivityId())
                .quantity(oi.getQuantity()).status(oi.getStatus())
                .build();
    }

    // ===== 旧接口（委托新接口，迁移后废弃） =====

    public java.util.List<SaleableInventoryDTO> batchQuerySaleableInventory(java.util.List<Long> skuIds, Long activityId) {
        if (skuIds == null || skuIds.isEmpty()) {
            return java.util.Collections.emptyList();
        }
        java.util.List<Stock> stocks = stockRepository.findBySkuIds(skuIds);
        java.util.Map<Long, Stock> stockMap = stocks.stream()
                .collect(java.util.stream.Collectors.toMap(Stock::getSkuId, s -> s));
        java.util.Map<Long, ActivityQuota> quotaMap;
        if (activityId != null) {
            quotaMap = activityQuotaRepository.findByActivityIdAndSkuIds(activityId, skuIds).stream()
                    .collect(java.util.stream.Collectors.toMap(ActivityQuota::getSkuId, q -> q));
        } else {
            quotaMap = java.util.Collections.emptyMap();
        }
        return skuIds.stream().map(skuId -> {
            Stock st = stockMap.get(skuId);
            ActivityQuota q = quotaMap.get(skuId);
            return SaleableInventoryDTO.builder()
                    .skuId(skuId)
                    .availableStock(st != null ? st.getAvailableStock() : null)
                    .lockedStock(st != null ? st.getLockedStock() : null)
                    .soldStock(st != null ? st.getSoldStock() : null)
                    .activityId(activityId)
                    .availableQuota(q != null ? q.getAvailableQuota() : null)
                    .lockedQuota(q != null ? q.getLockedQuota() : null)
                    .usedQuota(q != null ? q.getUsedQuota() : null)
                    .build();
        }).collect(java.util.stream.Collectors.toList());
    }

    public StockResponseDTO queryStock(QueryStockRequestDTO request) {
        Stock stock = stockDomainService.getStock(request.getSkuId());
        StockResponseDTO.StockResponseDTOBuilder builder = StockResponseDTO.builder()
                .skuId(stock.getSkuId())
                .totalStock(stock.getTotalStock())
                .availableStock(stock.getAvailableStock())
                .lockedStock(stock.getLockedStock())
                .soldStock(stock.getSoldStock());

        if (request.getActivityId() != null) {
            ActivityQuota quota = activityQuotaRepository.findByActivityIdAndSkuId(request.getActivityId(), request.getSkuId());
            if (quota != null) {
                builder.activityId(quota.getActivityId())
                        .totalQuota(quota.getTotalQuota())
                        .availableQuota(quota.getAvailableQuota())
                        .lockedQuota(quota.getLockedQuota())
                        .usedQuota(quota.getUsedQuota());
            }
        }
        return builder.build();
    }

    @Transactional
    public LockInventoryResponseDTO lockInventory(LockInventoryCommandDTO request) {
        ReserveInventoryResponseDTO r = reserveInventory(ReserveInventoryRequestDTO.builder()
                .requestId(request.getRequestId()).skuId(request.getSkuId())
                .activityId(request.getActivityId()).quantity(request.getQuantity()).build());
        return LockInventoryResponseDTO.builder()
                .requestId(r.getRequestId())
                .deductionId(r.getOrderInventoryId())
                .orderInventoryId(r.getOrderInventoryId())
                .status(r.getStatus())
                .success(true)
                .build();
    }

    @Transactional
    public void markDeductionSuccess(MarkDeductionSuccessCommandDTO request) {
        bindOrderInventory(BindOrderInventoryRequestDTO.builder()
                .requestId(request.getRequestId()).orderId(request.getOrderId()).build());
    }

    @Transactional
    public void confirmInventory(ConfirmInventoryCommandDTO request) {
        stockDomainService.confirmInventory(request.getOrderId());
    }

    @Transactional
    public void releaseInventory(ReleaseInventoryCommandDTO request) {
        stockDomainService.releaseInventory(request.getOrderId());
    }

    @Transactional
    public void refundInventory(RefundInventoryCommandDTO request) {
        stockDomainService.refundInventory(request.getRefundId(), request.getOrderId());
    }

    @Transactional
    public int compensateGhostLocks(long timeoutSeconds) {
        return stockDomainService.compensateGhostLocks(timeoutSeconds);
    }
}
