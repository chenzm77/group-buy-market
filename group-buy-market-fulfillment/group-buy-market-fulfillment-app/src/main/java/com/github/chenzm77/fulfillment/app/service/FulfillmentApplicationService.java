package com.github.chenzm77.fulfillment.app.service;

import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.fulfillment.api.dto.*;
import com.github.chenzm77.fulfillment.app.integration.inbound.command.CancelFulfillmentCommandMessage;
import com.github.chenzm77.fulfillment.app.integration.inbound.command.CreateFulfillmentCommandMessage;
import com.github.chenzm77.fulfillment.app.integration.outbound.event.*;
import com.github.chenzm77.fulfillment.app.port.IntegrationMessagePublisher;
import com.github.chenzm77.fulfillment.domain.fulfillment.model.aggregate.FulfillmentOrder;
import com.github.chenzm77.fulfillment.domain.fulfillment.model.valueobject.*;
import com.github.chenzm77.fulfillment.domain.fulfillment.repository.FulfillmentOrderRepository;
import com.github.chenzm77.fulfillment.types.enums.ResponseCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Set;

import static com.github.chenzm77.fulfillment.types.common.Constants.FulfillmentStatus.*;
import static com.github.chenzm77.fulfillment.types.common.Constants.MqTag.*;
import static com.github.chenzm77.fulfillment.types.common.Constants.MqTopic.FULFILLMENT_EVENT;

@Service
@RequiredArgsConstructor
public class FulfillmentApplicationService {
    private final FulfillmentOrderRepository orders;
    private final IntegrationMessagePublisher publisher;

    @Transactional
    public void createFulfillment(CreateFulfillmentCommandMessage command) {
        var address = command.getAddressSnapshot();
        if (command.getOrderId() == null || command.getUserId() == null
                || address == null || command.getItems() == null || command.getItems().isEmpty()) {
            throw new IllegalArgumentException("创建履约单缺少订单、地址或商品明细");
        }
        var snapshot = new ShippingAddress(address.getReceiverName(), address.getReceiverPhone(),
                address.getProvince(), address.getCity(), address.getDistrict(), address.getDetailAddress());
        List<FulfillmentItem> items = command.getItems().stream()
                .map(item -> new FulfillmentItem(item.getSkuId(), item.getQuantity())).toList();
        // 唯一键保护首次创建和提前取消，重复创建保留先落库的状态。
        orders.saveIfAbsent(FulfillmentOrder.create(command.getOrderId(), command.getUserId(), snapshot, items));
    }

    @Transactional
    public void cancelFulfillment(CancelFulfillmentCommandMessage command) {
        if (command.getOrderId() == null || command.getUserId() == null
                || command.getRefundNo() == null || command.getRefundVersion() <= 0) {
            throw new IllegalArgumentException("取消履约缺少订单或退款标识");
        }
        Long orderId = command.getOrderId();
        // 先插入，唯一键会等待同一订单的创建提交。订单已存在时继续持锁判断能否停止发货。
        orders.saveIfAbsent(FulfillmentOrder.canceled(orderId, command.getUserId()));
        FulfillmentOrder order = require(orders.lockByOrderId(orderId));
        order.assertOwner(command.getUserId());
        if (order.cancel())
            orders.update(order);
        String tag = CANCELED.equals(order.getStatus()) ? FULFILLMENT_CANCELED : FULFILLMENT_CANCEL_REJECTED;
        var result = new FulfillmentCancellationResult(orderId, command.getRefundNo(),
                command.getRefundVersion(), order.getStatus(), System.currentTimeMillis());
        publish(tag, orderId, result, command.getRefundNo() + ":" + command.getRefundVersion());
    }

    @Transactional
    public void shipFulfillment(ShipFulfillmentCommandDTO request) {
        var logistics = new LogisticsInfo(request.getLogisticsCompany(), request.getLogisticsNo());
        FulfillmentOrder order = require(orders.lockByOrderId(request.getOrderId()));
        if (!order.ship(logistics))
            return;
        orders.update(order);
        publish(FULFILLMENT_SHIPPED, order.getOrderId(),
                new FulfillmentShippedEvent(order.getOrderId(), logistics.company(), logistics.trackingNumber()),
                order.getOrderId().toString());
    }

    @Transactional
    public void arriveFulfillment(ArriveFulfillmentCommandDTO request) {
        FulfillmentOrder order = require(orders.lockByOrderId(request.getOrderId()));
        if (!order.arrive()) return;
        orders.update(order);
        publish(FULFILLMENT_ARRIVED, order.getOrderId(), new FulfillmentArrivedEvent(order.getOrderId()),
                order.getOrderId().toString());
    }

    @Transactional
    public void receiveFulfillment(ReceiveFulfillmentCommandDTO request, Long userId) {
        FulfillmentOrder order = require(orders.lockByOrderId(request.getOrderId()));
        order.assertOwner(userId);
        if (!order.receive()) return;
        orders.update(order);
        publish(FULFILLMENT_RECEIVED, order.getOrderId(), new FulfillmentReceivedEvent(
                order.getOrderId(), order.getReceiveTime() * 1000L), order.getOrderId().toString());
    }

    public FulfillmentDTO queryFulfillment(QueryFulfillmentRequestDTO request) {
        return toDto(require(orders.findByOrderId(request.getOrderId())));
    }

    public FulfillmentDTO queryMyFulfillment(QueryFulfillmentRequestDTO request, Long userId) {
        FulfillmentOrder order = require(orders.findByOrderId(request.getOrderId()));
        order.assertOwner(userId);
        return toDto(order);
    }

    public List<FulfillmentDTO> listFulfillments(ListFulfillmentsRequestDTO request) {
        String status = request.getStatus();
        int page = request.getPage() == null ? 1 : request.getPage();
        int size = request.getPageSize() == null ? 20 : request.getPageSize();
        if (page < 1 || size < 1 || size > 100 || (status != null
                && !Set.of(WAIT_SHIP, SHIPPED, ARRIVED, RECEIVED, CANCELED).contains(status))) {
            throw failure(ResponseCode.INVALID_PARAMETER);
        }
        return orders.list(status, size, (long) (page - 1) * size).stream().map(this::toDto).toList();
    }

    private void publish(String tag, Long orderId, Object payload, String deduplicationKey) {
        String key = orderId.toString();
        publisher.publish(FULFILLMENT_EVENT, tag, payload, key, tag + ":" + deduplicationKey, key);
    }

    private FulfillmentOrder require(FulfillmentOrder order) {
        if (order == null) throw failure(ResponseCode.FULFILLMENT_NOT_FOUND);
        return order;
    }

    private AppException failure(ResponseCode code) {
        return new AppException(code.getCode(), code.getInfo(), code.getCategory());
    }

    private FulfillmentDTO toDto(FulfillmentOrder order) {
        var items = order.getItems() == null ? List.<FulfillmentDTO.Item>of() : order.getItems().stream()
                .map(item -> new FulfillmentDTO.Item(item.getSkuId(), item.getQuantity())).toList();
        var address = order.getAddressSnapshot();
        var snapshot = address == null ? null : new FulfillmentDTO.Address(address.getReceiverName(), address.getReceiverPhone(),
                address.getProvince(), address.getCity(), address.getDistrict(), address.getDetailAddress());
        return FulfillmentDTO.builder().id(order.getId()).orderId(order.getOrderId()).userId(order.getUserId())
                .addressSnapshot(snapshot)
                .items(items).status(order.getStatus()).logisticsCompany(order.getLogisticsCompany())
                .logisticsNo(order.getLogisticsNo()).shipTime(order.getShipTime()).receiveTime(order.getReceiveTime())
                .createTime(order.getCreateTime()).updateTime(order.getUpdateTime()).build();
    }
}
