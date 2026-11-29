package com.github.chenzm77.goods.domain.sales.service.impl;

import com.github.chenzm77.goods.domain.sales.model.aggregate.ProductSalesStats;
import com.github.chenzm77.goods.domain.sales.model.entity.SalesEventLog;
import com.github.chenzm77.goods.domain.sales.repository.ProductSalesRepository;
import com.github.chenzm77.goods.domain.sales.service.SalesDomainService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import jakarta.annotation.Resource;
import java.util.UUID;
import java.time.Instant;

@Slf4j
@Service
public class SalesDomainServiceImpl implements SalesDomainService {
    private static final String TYPE_READY_TO_SHIP = "ORDER_READY_TO_SHIP";
    private static final String TYPE_REFUNDED = "ORDER_REFUNDED";

    @Resource
    private ProductSalesRepository productSalesRepository;

    @Override
    public ProductSalesStats findStatsBySpuId(Long spuId) {
        return productSalesRepository.findBySpuId(spuId);
    }

    @Override
    public ProductSalesStats applyReadyToShip(Long orderId, Long spuId, Integer quantity) {
        return apply(orderId, spuId, quantity, TYPE_READY_TO_SHIP, true);
    }

    @Override
    public ProductSalesStats applyRefunded(Long orderId, Long spuId, Integer quantity) {
        return apply(orderId, spuId, quantity, TYPE_REFUNDED, false);
    }

    private ProductSalesStats apply(Long orderId, Long spuId, Integer quantity,
                                    String messageType, boolean readyToShip) {
        if (orderId == null || spuId == null || quantity == null || quantity <= 0) {
            throw new IllegalArgumentException("销量事件缺少有效 orderId/spuId/quantity");
        }
        if (!productSalesRepository.tryInsertEventLog(
                SalesEventLog.of(UUID.randomUUID().toString(), messageType, orderId, spuId))) {
            log.debug("event=goods.sales.duplicate orderId={} spuId={} messageType={}", orderId, spuId, messageType);
            return null;
        }
        log.info("event=goods.sales.applying_in_tx orderId={} spuId={} messageType={} quantity={}",
                orderId, spuId, messageType, quantity);
        return productSalesRepository.applyDelta(spuId,
                readyToShip ? quantity.longValue() : 0L,
                readyToShip ? 0L : quantity.longValue(),
                Instant.now().getEpochSecond());
    }
}
