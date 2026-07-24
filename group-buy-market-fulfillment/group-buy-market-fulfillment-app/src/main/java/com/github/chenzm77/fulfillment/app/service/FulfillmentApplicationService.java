package com.github.chenzm77.fulfillment.app.service;

import com.github.chenzm77.fulfillment.api.dto.*;
import com.github.chenzm77.fulfillment.domain.acl.OrderProvider;
import com.github.chenzm77.fulfillment.domain.fulfillment.model.aggregate.FulfillmentOrder;
import com.github.chenzm77.fulfillment.domain.service.FulfillmentDomainService;
import com.github.chenzm77.fulfillment.types.common.Constants;
import com.github.chenzm77.fulfillment.types.enums.ResponseCode;
import com.github.chenzm77.fulfillment.types.exception.AppException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;

@Service
public class FulfillmentApplicationService {

    @Resource
    private FulfillmentDomainService fulfillmentDomainService;
    @Resource
    private OrderProvider orderProvider;

    @Transactional
    public void createFulfillment(CreateFulfillmentCommandDTO request) {
        OrderProvider.OrderInfo orderInfo = orderProvider.getOrderInfo(request.getOrderId());
        if (!Constants.FulfillmentStatus.WAIT_SHIP.equals(orderInfo.getStatus())) {
            throw new AppException(ResponseCode.FULFILLMENT_STATUS_INVALID.getCode(), "订单当前状态不可创建履约单");
        }
        fulfillmentDomainService.create(orderInfo.getOrderId(), orderInfo.getUserId(), "addressId=" + orderInfo.getAddressId());
    }

    @Transactional
    public void shipFulfillment(ShipFulfillmentCommandDTO request) {
        fulfillmentDomainService.ship(request.getOrderId(), request.getLogisticsCompany(), request.getLogisticsNo());
    }

    @Transactional
    public void receiveFulfillment(ReceiveFulfillmentCommandDTO request) {
        fulfillmentDomainService.receive(request.getOrderId());
    }

    @Transactional
    public void refundFulfillment(RefundFulfillmentCommandDTO request) {
        fulfillmentDomainService.refund(request.getOrderId());
    }

    public FulfillmentDTO queryFulfillment(QueryFulfillmentRequestDTO request) {
        FulfillmentOrder order = fulfillmentDomainService.get(request.getOrderId());
        return FulfillmentDTO.builder().id(order.getId()).orderId(order.getOrderId()).userId(order.getUserId())
                .addressSnapshot(order.getAddressSnapshot()).status(order.getStatus()).logisticsCompany(order.getLogisticsCompany())
                .logisticsNo(order.getLogisticsNo()).shipTime(order.getShipTime()).receiveTime(order.getReceiveTime())
                .createTime(order.getCreateTime()).updateTime(order.getUpdateTime()).build();
    }
}
