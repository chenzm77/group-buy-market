package com.github.chenzm77.inventory.domain.stock.service.impl;

import com.github.chenzm77.inventory.domain.activityquota.model.aggregate.ActivityQuota;
import com.github.chenzm77.inventory.domain.activityquota.repository.ActivityQuotaRepository;
import com.github.chenzm77.inventory.domain.deduction.model.aggregate.InventoryDeduction;
import com.github.chenzm77.inventory.domain.deduction.repository.InventoryDeductionRepository;
import com.github.chenzm77.inventory.domain.stock.model.aggregate.Stock;
import com.github.chenzm77.inventory.domain.stock.repository.StockRepository;
import com.github.chenzm77.inventory.domain.stock.service.StockDomainService;
import com.github.chenzm77.inventory.domain.stocklog.model.aggregate.StockLog;
import com.github.chenzm77.inventory.domain.stocklog.repository.StockLogRepository;
import com.github.chenzm77.inventory.types.common.Constants;
import com.github.chenzm77.inventory.types.enums.ResponseCode;
import com.github.chenzm77.inventory.types.exception.AppException;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;
import java.util.List;

@Service
public class StockDomainServiceImpl implements StockDomainService {

    @Resource
    private StockRepository stockRepository;

    @Resource
    private ActivityQuotaRepository activityQuotaRepository;

    @Resource
    private InventoryDeductionRepository deductionRepository;

    @Resource
    private StockLogRepository stockLogRepository;

    @Override
    public Stock getStock(Long skuId) {
        Stock stock = stockRepository.findBySkuId(skuId);
        if (stock == null) {
            throw new AppException(ResponseCode.STOCK_NOT_FOUND.getCode(), ResponseCode.STOCK_NOT_FOUND.getInfo());
        }
        return stock;
    }

    @Override
    public InventoryDeduction lockInventory(String requestId, Long skuId, Long activityId, Integer quantity) {
        // 1. 幂等检查：已存在扣减记录
        InventoryDeduction existing = deductionRepository.findByRequestId(requestId);
        if (existing != null) {
            if (existing.isSuccess()) {
                return existing;
            }
            if (existing.isProcessing()) {
                throw new AppException(ResponseCode.DEDUCTION_PROCESSING.getCode(), ResponseCode.DEDUCTION_PROCESSING.getInfo());
            }
            throw new AppException(ResponseCode.DEDUCTION_FAILED.getCode(), ResponseCode.DEDUCTION_FAILED.getInfo());
        }

        // 2. 插入扣减记录 PROCESSING
        InventoryDeduction deduction = InventoryDeduction.builder()
                .requestId(requestId).skuId(skuId).activityId(activityId).quantity(quantity).build();
        deduction.create();
        deductionRepository.save(deduction);

        // 3. CAS锁SKU库存
        int updated = stockRepository.lockStock(skuId, quantity);
        if (updated != 1) {
            throw new AppException(ResponseCode.STOCK_INSUFFICIENT.getCode(), ResponseCode.STOCK_INSUFFICIENT.getInfo());
        }

        // 4. 如果是拼团订单，CAS锁活动限额
        if (activityId != null) {
            int quotaUpdated = activityQuotaRepository.lockQuota(activityId, skuId, quantity);
            if (quotaUpdated != 1) {
                // 回滚库存锁定
                stockRepository.releaseStock(skuId, quantity);
                throw new AppException(ResponseCode.QUOTA_INSUFFICIENT.getCode(), ResponseCode.QUOTA_INSUFFICIENT.getInfo());
            }
        }

        return deduction;
    }

    @Override
    public void markDeductionSuccess(String requestId, Long orderId) {
        InventoryDeduction deduction = deductionRepository.findByRequestId(requestId);
        if (deduction == null) {
            throw new AppException(ResponseCode.INVALID_PARAMETER.getCode(), "扣减记录不存在");
        }
        if (deduction.isSuccess()) {
            return;
        }
        deductionRepository.updateStatus(deduction.getId(), Constants.DeductionStatus.SUCCESS, orderId);
    }

    @Override
    public void confirmInventory(Long orderId, Long skuId, Long activityId, Integer quantity) {
        String bizKey = orderId + "_CONFIRM";
        StockLog existing = stockLogRepository.findByBizKeyAndBizType(bizKey, Constants.BizType.CONFIRM);
        if (existing != null) {
            return; // 幂等
        }

        int updated = stockRepository.confirmStock(skuId, quantity);
        if (updated != 1) {
            throw new AppException(ResponseCode.STOCK_INSUFFICIENT.getCode(), "确认库存失败");
        }

        if (activityId != null) {
            activityQuotaRepository.confirmQuota(activityId, skuId, quantity);
        }

        StockLog log = StockLog.builder()
                .bizKey(bizKey).bizType(Constants.BizType.CONFIRM)
                .skuId(skuId).activityId(activityId).quantity(quantity).build();
        log.create();
        stockLogRepository.save(log);
    }

    @Override
    public void releaseInventory(Long orderId, Long skuId, Long activityId, Integer quantity) {
        String bizKey = orderId + "_RELEASE";
        StockLog existing = stockLogRepository.findByBizKeyAndBizType(bizKey, Constants.BizType.RELEASE);
        if (existing != null) {
            return;
        }

        int updated = stockRepository.releaseStock(skuId, quantity);
        if (updated != 1) {
            throw new AppException(ResponseCode.STOCK_INSUFFICIENT.getCode(), "释放库存失败");
        }

        if (activityId != null) {
            activityQuotaRepository.releaseQuota(activityId, skuId, quantity);
        }

        StockLog log = StockLog.builder()
                .bizKey(bizKey).bizType(Constants.BizType.RELEASE)
                .skuId(skuId).activityId(activityId).quantity(quantity).build();
        log.create();
        stockLogRepository.save(log);
    }

    @Override
    public void refundInventory(String refundId, Long orderId, Long skuId, Long activityId, Integer quantity) {
        String bizKey = refundId + "_REFUND";
        StockLog existing = stockLogRepository.findByBizKeyAndBizType(bizKey, Constants.BizType.REFUND);
        if (existing != null) {
            return;
        }

        int updated = stockRepository.refundStock(skuId, quantity);
        if (updated != 1) {
            throw new AppException(ResponseCode.STOCK_INSUFFICIENT.getCode(), "退回库存失败");
        }

        if (activityId != null) {
            activityQuotaRepository.refundQuota(activityId, skuId, quantity);
        }

        StockLog log = StockLog.builder()
                .bizKey(bizKey).bizType(Constants.BizType.REFUND)
                .skuId(skuId).activityId(activityId).quantity(quantity).build();
        log.create();
        stockLogRepository.save(log);
    }

    @Override
    public int compensateGhostDeductions(long timeoutSeconds) {
        List<InventoryDeduction> ghostList = deductionRepository.findProcessingTimeout(timeoutSeconds);
        int count = 0;
        for (InventoryDeduction d : ghostList) {
            // 反向释放库存
            stockRepository.releaseStock(d.getSkuId(), d.getQuantity());
            if (d.getActivityId() != null) {
                activityQuotaRepository.releaseQuota(d.getActivityId(), d.getSkuId(), d.getQuantity());
            }
            deductionRepository.updateStatus(d.getId(), Constants.DeductionStatus.COMPENSATED, null);

            // 写补偿流水
            String bizKey = "GHOST_" + d.getId();
            StockLog log = StockLog.builder()
                    .bizKey(bizKey).bizType(Constants.BizType.COMPENSATE)
                    .skuId(d.getSkuId()).activityId(d.getActivityId()).quantity(d.getQuantity()).build();
            log.create();
            stockLogRepository.save(log);
            count++;
        }
        return count;
    }
}
