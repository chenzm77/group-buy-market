package com.github.chenzm77.goods.app.service;

import com.github.chenzm77.goods.app.integration.inbound.event.OrderReadyToShipEventMessage;
import com.github.chenzm77.goods.app.integration.outbound.event.ProductSalesChangedEvent;
import com.github.chenzm77.goods.app.port.IntegrationMessagePublisher;
import com.github.chenzm77.goods.domain.sales.model.aggregate.ProductSalesStats;
import com.github.chenzm77.goods.domain.sales.service.SalesDomainService;
import com.github.chenzm77.goods.types.common.Constants;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import jakarta.annotation.Resource;

/** 按首次进入待发货的订单累计 SPU 销量，同事务保存去重记录和销量变更消息。 */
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

    private void publishIfChanged(ProductSalesStats stats) {
        if (stats == null) {
            return;
        }
        ProductSalesChangedEvent event = ProductSalesChangedEvent.builder()
                .spuId(stats.getSpuId())
                .effectiveSaleQuantity(stats.getEffectiveSaleQuantity())
                .projectionVersion(stats.getVersion())
                .build();
        String spuId = String.valueOf(stats.getSpuId());
        integrationMessagePublisher.publish(Constants.MqTopic.GOODS_EVENT,
                Constants.MqTag.PRODUCT_SALES_CHANGED, event, spuId,
                "ProductSalesChanged:" + spuId + ":" + stats.getVersion(), spuId);
    }
}
