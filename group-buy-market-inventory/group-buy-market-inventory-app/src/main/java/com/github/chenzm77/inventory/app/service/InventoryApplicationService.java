package com.github.chenzm77.inventory.app.service;

import com.github.chenzm77.inventory.api.dto.ConfirmInventoryCommandDTO;
import com.github.chenzm77.inventory.api.dto.LockInventoryCommandDTO;
import com.github.chenzm77.inventory.api.dto.LockInventoryResponseDTO;
import com.github.chenzm77.inventory.api.dto.MarkDeductionSuccessCommandDTO;
import com.github.chenzm77.inventory.api.dto.QueryStockRequestDTO;
import com.github.chenzm77.inventory.api.dto.RefundInventoryCommandDTO;
import com.github.chenzm77.inventory.api.dto.ReleaseInventoryCommandDTO;
import com.github.chenzm77.inventory.api.dto.StockResponseDTO;
import com.github.chenzm77.inventory.domain.activityquota.model.aggregate.ActivityQuota;
import com.github.chenzm77.inventory.domain.activityquota.repository.ActivityQuotaRepository;
import com.github.chenzm77.inventory.domain.orderinventory.model.aggregate.OrderInventory;
import com.github.chenzm77.inventory.domain.stock.model.aggregate.Stock;
import com.github.chenzm77.inventory.domain.service.StockDomainService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;

@Service
public class InventoryApplicationService {

    @Resource
    private StockDomainService stockDomainService;

    @Resource
    private ActivityQuotaRepository activityQuotaRepository;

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
        OrderInventory oi = stockDomainService.lockInventory(
                request.getRequestId(), request.getSkuId(), request.getActivityId(), request.getQuantity());
        return LockInventoryResponseDTO.builder()
                .requestId(oi.getRequestId())
                .success(oi.isLockSuccess())
                .deductionId(oi.getId())       // 兼容旧字段
                .orderInventoryId(oi.getId())  // v2.0 新增
                .status(oi.getStatus())        // v2.0 新增
                .build();
    }

    @Transactional
    public void markDeductionSuccess(MarkDeductionSuccessCommandDTO request) {
        // v2.0：内部已改为 bindOrderInventory
        stockDomainService.bindOrderInventory(request.getRequestId(), request.getOrderId());
    }

    @Transactional
    public void confirmInventory(ConfirmInventoryCommandDTO request) {
        // v2.0：只信任 orderId，不从外部取 skuId/activityId/quantity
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
