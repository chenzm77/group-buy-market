package com.github.chenzm77.goods.app.service;

import com.github.chenzm77.goods.app.integration.inbound.event.OrderReadyToShipEventMessage;
import com.github.chenzm77.goods.app.integration.inbound.event.OrderRefundedEventMessage;
import com.github.chenzm77.goods.app.integration.outbound.event.ProductSalesChangedEvent;
import com.github.chenzm77.goods.app.port.IntegrationMessagePublisher;
import com.github.chenzm77.goods.domain.sales.model.aggregate.ProductSalesStats;
import com.github.chenzm77.goods.domain.sales.service.SalesDomainService;
import com.github.chenzm77.goods.types.common.Constants;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import jakarta.annotation.Resource;

/**
 * v2.1：销量投影（消费 order 销售事实，event log + stats + version 同事务更新，发布绝对值）。
 * 口径：effective = 订单首次进入 WAIT_SHIP 累计；refunded = 首次 REFUNDED 累计；net = max(0, effective - refunded)。
 */
@Service
public class SalesProjectionService {

    @Resource
    private SalesDomainService salesDomainService;

    @Resource
    private IntegrationMessagePublisher integrationMessagePublisher;

    @Transactional
    public void handleOrderReadyToShip(OrderReadyToShipEventMessage msg) {
        if (msg == null || msg.getOrderId() == null || msg.getSpuId() == null || msg.getTotalQuantity() == null) {
            throw new IllegalArgumentException("OrderReadyToShip 缺少必填 orderId/spuId/totalQuantity");
        }
        publishIfChanged(salesDomainService.applyReadyToShip(
                msg.getOrderId(), msg.getSpuId(), msg.getTotalQuantity()));
    }

    @Transactional
    public void handleOrderRefunded(OrderRefundedEventMessage msg) {
        if (msg == null || msg.getOrderId() == null || msg.getSpuId() == null || msg.getTotalQuantity() == null) {
            throw new IllegalArgumentException("OrderRefunded 缺少必填 orderId/spuId/totalQuantity");
        }
        publishIfChanged(salesDomainService.applyRefunded(
                msg.getOrderId(), msg.getSpuId(), msg.getTotalQuantity()));
    }

    private void publishIfChanged(ProductSalesStats stats) {
        if (stats == null) {
            return;
        }
        ProductSalesChangedEvent event = ProductSalesChangedEvent.builder()
                .spuId(stats.getSpuId())
                .effectiveSaleQuantity(stats.getEffectiveSaleQuantity())
                .refundedQuantity(stats.getRefundedQuantity())
                .netSaleQuantity(stats.net())
                .projectionVersion(stats.getVersion())
                .build();
        String spuId = String.valueOf(stats.getSpuId());
        integrationMessagePublisher.publish(Constants.MqTopic.GOODS_EVENT,
                Constants.MqTag.PRODUCT_SALES_CHANGED, event, spuId,
                "ProductSalesChanged:" + spuId + ":" + stats.getVersion(), spuId);
    }
}
