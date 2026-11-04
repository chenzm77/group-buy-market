package com.github.chenzm77.fulfillment.trigger.rpc;

import com.github.chenzm77.fulfillment.api.dto.FulfillmentDTO;
import com.github.chenzm77.fulfillment.domain.fulfillment.model.aggregate.FulfillmentOrder;

/** RPC 契约与内部模型的显式适配；只转换数据，不承接事务或业务规则。 */
final class FulfillmentRpcAssembler {

    private FulfillmentRpcAssembler() {
    }

    static FulfillmentDTO toResponse(FulfillmentOrder order) {
        return FulfillmentDTO.builder().id(order.getId()).orderId(order.getOrderId()).userId(order.getUserId())
                .addressSnapshot(order.getAddressSnapshot()).status(order.getStatus())
                .logisticsCompany(order.getLogisticsCompany()).logisticsNo(order.getLogisticsNo())
                .shipTime(order.getShipTime()).receiveTime(order.getReceiveTime())
                .createTime(order.getCreateTime()).updateTime(order.getUpdateTime()).build();
    }
}

