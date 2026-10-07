package com.github.chenzm77.fulfillment.infrastructure.adapter.repository;

import com.github.chenzm77.fulfillment.domain.fulfillment.model.aggregate.FulfillmentOrder;
import com.github.chenzm77.fulfillment.domain.fulfillment.repository.FulfillmentOrderRepository;
import com.github.chenzm77.fulfillment.infrastructure.dao.mapper.FulfillmentOrderMapper;
import com.github.chenzm77.fulfillment.infrastructure.dao.po.FulfillmentOrderPO;
import com.github.chenzm77.fulfillment.infrastructure.util.segment.SegmentIdGenerator;
import org.springframework.stereotype.Repository;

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
    public void save(FulfillmentOrder order) {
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
                .addressSnapshot(po.getAddressSnapshot()).status(po.getStatus()).logisticsCompany(po.getLogisticsCompany())
                .logisticsNo(po.getLogisticsNo()).shipTime(po.getShipTime()).receiveTime(po.getReceiveTime())
                .createTime(po.getCreateTime()).updateTime(po.getUpdateTime()).build();
    }

    private FulfillmentOrderPO toPO(FulfillmentOrder order) {
        FulfillmentOrderPO po = new FulfillmentOrderPO();
        po.setId(order.getId());
        po.setOrderId(order.getOrderId());
        po.setUserId(order.getUserId());
        po.setAddressSnapshot(order.getAddressSnapshot());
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
