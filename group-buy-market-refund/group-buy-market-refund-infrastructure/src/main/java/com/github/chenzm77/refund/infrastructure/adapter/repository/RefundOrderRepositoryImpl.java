package com.github.chenzm77.refund.infrastructure.adapter.repository;

import com.github.chenzm77.refund.domain.refund.model.aggregate.RefundOrder;
import com.github.chenzm77.refund.domain.refund.repository.RefundOrderRepository;
import com.github.chenzm77.refund.infrastructure.dao.mapper.RefundOrderMapper;
import com.github.chenzm77.refund.infrastructure.dao.po.RefundOrderPO;
import com.github.chenzm77.refund.infrastructure.util.segment.SegmentIdGenerator;
import org.springframework.stereotype.Repository;

import jakarta.annotation.Resource;

@Repository
public class RefundOrderRepositoryImpl implements RefundOrderRepository {

    @Resource
    private RefundOrderMapper refundOrderMapper;

    @Resource
    private SegmentIdGenerator idGenerator;

    @Override
    public RefundOrder findById(Long id) {
        RefundOrderPO po = refundOrderMapper.selectById(id);
        return po == null ? null : toEntity(po);
    }

    @Override
    public RefundOrder findByRefundNo(String refundNo) {
        RefundOrderPO po = refundOrderMapper.selectByRefundNo(refundNo);
        return po == null ? null : toEntity(po);
    }

    @Override
    public RefundOrder findByOrderId(Long orderId) {
        RefundOrderPO po = refundOrderMapper.selectByOrderId(orderId);
        return po == null ? null : toEntity(po);
    }

    @Override
    public void save(RefundOrder refundOrder) {
        if (refundOrder.getId() == null) {
            refundOrder.setId(idGenerator.nextId());
        }
        RefundOrderPO po = toPO(refundOrder);
        refundOrderMapper.insert(po);
    }

    @Override
    public void update(RefundOrder refundOrder) {
        refundOrderMapper.update(toPO(refundOrder));
    }

    private RefundOrder toEntity(RefundOrderPO po) {
        return RefundOrder.builder().id(po.getId()).refundNo(po.getRefundNo()).orderId(po.getOrderId()).userId(po.getUserId())
                .reason(po.getReason()).status(po.getStatus()).approveUserId(po.getApproveUserId()).approveTime(po.getApproveTime())
                .rejectReason(po.getRejectReason()).failReason(po.getFailReason())
                .returnLogisticsCompany(po.getReturnLogisticsCompany()).returnLogisticsNo(po.getReturnLogisticsNo())
                .returnShipTime(po.getReturnShipTime()).refundTime(po.getRefundTime())
                .createTime(po.getCreateTime()).updateTime(po.getUpdateTime()).build();
    }

    private RefundOrderPO toPO(RefundOrder refundOrder) {
        RefundOrderPO po = new RefundOrderPO();
        po.setId(refundOrder.getId());
        po.setRefundNo(refundOrder.getRefundNo());
        po.setOrderId(refundOrder.getOrderId());
        po.setUserId(refundOrder.getUserId());
        po.setReason(refundOrder.getReason());
        po.setStatus(refundOrder.getStatus());
        po.setApproveUserId(refundOrder.getApproveUserId());
        po.setApproveTime(refundOrder.getApproveTime());
        po.setRejectReason(refundOrder.getRejectReason());
        po.setFailReason(refundOrder.getFailReason());
        po.setReturnLogisticsCompany(refundOrder.getReturnLogisticsCompany());
        po.setReturnLogisticsNo(refundOrder.getReturnLogisticsNo());
        po.setReturnShipTime(refundOrder.getReturnShipTime());
        po.setRefundTime(refundOrder.getRefundTime());
        po.setCreateTime(refundOrder.getCreateTime());
        po.setUpdateTime(refundOrder.getUpdateTime());
        return po;
    }
}
