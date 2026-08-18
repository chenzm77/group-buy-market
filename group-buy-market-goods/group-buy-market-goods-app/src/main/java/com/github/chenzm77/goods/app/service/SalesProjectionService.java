package com.github.chenzm77.goods.app.service;

import com.github.chenzm77.goods.app.message.OrderReadyToShipMessage;
import com.github.chenzm77.goods.app.message.OrderRefundedMessage;
import com.github.chenzm77.goods.app.message.ProductSalesChangedMessage;
import com.github.chenzm77.goods.domain.event.publisher.DomainEventPublisher;
import com.github.chenzm77.goods.domain.sales.model.aggregate.ProductSalesStats;
import com.github.chenzm77.goods.domain.sales.model.entity.SalesEventLog;
import com.github.chenzm77.goods.domain.sales.repository.ProductSalesRepository;
import com.github.chenzm77.goods.types.common.Constants;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.util.UUID;

/**
 * v2.1：销量投影（消费 order 销售事实，event log + stats + version 同事务更新，发布绝对值）。
 * 口径：effective = 订单首次进入 WAIT_SHIP 累计；refunded = 首次 REFUNDED 累计；net = max(0, effective - refunded)。
 */
@Service
public class SalesProjectionService {

    private static final String TYPE_READY_TO_SHIP = "ORDER_READY_TO_SHIP";
    private static final String TYPE_REFUNDED = "ORDER_REFUNDED";

    @Resource
    private ProductSalesRepository productSalesRepository;

    @Resource
    private DomainEventPublisher domainEventPublisher;

    @Transactional
    public void handleOrderReadyToShip(OrderReadyToShipMessage msg) {
        if (msg == null || msg.getOrderId() == null || msg.getSpuId() == null || msg.getTotalQuantity() == null) {
            throw new IllegalArgumentException("OrderReadyToShip 缺少必填 orderId/spuId/totalQuantity");
        }
        applyEvent(msg.getOrderId(), msg.getSpuId(), msg.getTotalQuantity(), TYPE_READY_TO_SHIP, true);
    }

    @Transactional
    public void handleOrderRefunded(OrderRefundedMessage msg) {
        if (msg == null || msg.getOrderId() == null || msg.getSpuId() == null || msg.getTotalQuantity() == null) {
            throw new IllegalArgumentException("OrderRefunded 缺少必填 orderId/spuId/totalQuantity");
        }
        applyEvent(msg.getOrderId(), msg.getSpuId(), msg.getTotalQuantity(), TYPE_REFUNDED, false);
    }

    private void applyEvent(Long orderId, Long spuId, Integer quantity, String messageType, boolean readyToShip) {
        // 幂等：同一 orderId+messageType 已消费则跳过（重复消息不重复累计）
        if (productSalesRepository.existsEventLog(orderId, messageType)) {
            return;
        }
        productSalesRepository.insertEventLog(
                SalesEventLog.of(UUID.randomUUID().toString(), messageType, orderId, spuId));

        ProductSalesStats stats = productSalesRepository.findBySpuId(spuId);
        if (stats == null) {
            stats = new ProductSalesStats();
            stats.init(spuId);
        }
        if (readyToShip) {
            stats.applyReadyToShip(quantity);
        } else {
            stats.applyRefunded(quantity);
        }
        productSalesRepository.save(stats);

        // 发布销量变化（绝对值 + version）
        domainEventPublisher.publish(Constants.MqTopic.GOODS_EVENT, Constants.MqTag.PRODUCT_SALES_CHANGED,
                ProductSalesChangedMessage.builder()
                        .spuId(stats.getSpuId())
                        .effectiveSaleQuantity(stats.getEffectiveSaleQuantity())
                        .refundedQuantity(stats.getRefundedQuantity())
                        .netSaleQuantity(stats.net())
                        .projectionVersion(stats.getVersion())
                        .build());
    }
}
