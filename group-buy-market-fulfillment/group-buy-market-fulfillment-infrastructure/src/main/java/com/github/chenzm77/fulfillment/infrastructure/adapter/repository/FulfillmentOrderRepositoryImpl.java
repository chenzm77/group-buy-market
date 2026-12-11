package com.github.chenzm77.fulfillment.infrastructure.adapter.repository;

import com.github.chenzm77.fulfillment.domain.fulfillment.model.aggregate.FulfillmentOrder;
import com.github.chenzm77.fulfillment.domain.fulfillment.repository.FulfillmentOrderRepository;
import com.github.chenzm77.fulfillment.infrastructure.dao.mapper.FulfillmentOrderMapper;
import com.github.chenzm77.fulfillment.infrastructure.dao.po.FulfillmentOrderPO;
import com.github.chenzm77.fulfillment.infrastructure.util.segment.SegmentIdGenerator;
import org.springframework.stereotype.Repository;
import com.alibaba.fastjson.JSON;
import com.github.chenzm77.fulfillment.domain.fulfillment.model.valueobject.ShippingAddress;
import com.github.chenzm77.fulfillment.domain.fulfillment.model.valueobject.FulfillmentItem;
import java.util.List;

import jakarta.annotation.Resource;

@Repository
public class FulfillmentOrderRepositoryImpl implements FulfillmentOrderRepository {

    @Resource
    private FulfillmentOrderMapper fulfillmentOrderMapper;

    @Resource
    private SegmentIdGenerator idGenerator;

    @Override
    public FulfillmentOrder findByOrderId(Long orderId) {
        FulfillmentOrderPO po = fulfillmentOrderMapper.selectByOrderId(orderId);
        return po == null ? null : toEntity(po);
    }

    @Override
    public FulfillmentOrder lockByOrderId(Long orderId) {
        var po = fulfillmentOrderMapper.lockByOrderId(orderId);
        return po == null ? null : toEntity(po);
    }

    @Override
    public List<FulfillmentOrder> list(String status, int limit, long offset) {
        return fulfillmentOrderMapper.list(status, limit, offset).stream().map(this::toEntity).toList();
    }

    @Override
    public void saveIfAbsent(FulfillmentOrder order) {
        if (order.getId() == null) {
            order.setId(idGenerator.nextId());
        }
        FulfillmentOrderPO po = toPO(order);
        fulfillmentOrderMapper.insert(po);
    }

    @Override
    public void update(FulfillmentOrder order) {
        fulfillmentOrderMapper.update(toPO(order));
    }

    private FulfillmentOrder toEntity(FulfillmentOrderPO po) {
        return FulfillmentOrder.builder().id(po.getId()).orderId(po.getOrderId()).userId(po.getUserId())
                .addressSnapshot(JSON.parseObject(po.getAddressSnapshot(), ShippingAddress.class))
                .items(JSON.parseArray(po.getItemsJson(), FulfillmentItem.class)).status(po.getStatus()).logisticsCompany(po.getLogisticsCompany())
                .logisticsNo(po.getLogisticsNo()).shipTime(po.getShipTime()).receiveTime(po.getReceiveTime())
                .createTime(po.getCreateTime()).updateTime(po.getUpdateTime()).build();
    }

    private FulfillmentOrderPO toPO(FulfillmentOrder order) {
        FulfillmentOrderPO po = new FulfillmentOrderPO();
        po.setId(order.getId());
        po.setOrderId(order.getOrderId());
        po.setUserId(order.getUserId());
        po.setAddressSnapshot(order.getAddressSnapshot() == null ? null : JSON.toJSONString(order.getAddressSnapshot()));
        po.setItemsJson(order.getItems() == null ? null : JSON.toJSONString(order.getItems()));
        po.setStatus(order.getStatus());
        po.setLogisticsCompany(order.getLogisticsCompany());
        po.setLogisticsNo(order.getLogisticsNo());
        po.setShipTime(order.getShipTime());
        po.setReceiveTime(order.getReceiveTime());
        po.setCreateTime(order.getCreateTime());
        po.setUpdateTime(order.getUpdateTime());
        return po;
    }
}
