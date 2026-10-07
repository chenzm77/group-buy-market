package com.github.chenzm77.payment.infrastructure.adapter.repository;

import com.github.chenzm77.payment.domain.payment.model.aggregate.PaymentOrder;
import com.github.chenzm77.payment.domain.payment.repository.PaymentOrderRepository;
import com.github.chenzm77.payment.infrastructure.dao.mapper.PaymentOrderMapper;
import com.github.chenzm77.payment.infrastructure.dao.po.PaymentOrderPO;
import com.github.chenzm77.payment.infrastructure.util.segment.SegmentIdGenerator;
import org.springframework.stereotype.Repository;

import jakarta.annotation.Resource;

@Repository
public class PaymentOrderRepositoryImpl implements PaymentOrderRepository {

    @Resource
    private PaymentOrderMapper paymentOrderMapper;

    @Resource
    private SegmentIdGenerator idGenerator;

    @Override
    public PaymentOrder findByOrderId(Long orderId) {
        PaymentOrderPO po = paymentOrderMapper.selectByOrderId(orderId);
        return po == null ? null : toEntity(po);
    }

    @Override
    public PaymentOrder findByPaymentNo(String paymentNo) {
        PaymentOrderPO po = paymentOrderMapper.selectByPaymentNo(paymentNo);
        return po == null ? null : toEntity(po);
    }

    @Override
    public void save(PaymentOrder paymentOrder) {
        if (paymentOrder.getId() == null) {
            paymentOrder.setId(idGenerator.nextId());
        }
        PaymentOrderPO po = toPO(paymentOrder);
        paymentOrderMapper.insert(po);
    }

    @Override
    public void update(PaymentOrder paymentOrder) {
        paymentOrderMapper.update(toPO(paymentOrder));
    }

    @Override
    public int casUpdateStatus(Long id, String fromStatus, String toStatus) {
        return paymentOrderMapper.casUpdateStatus(id, fromStatus, toStatus);
    }

    private PaymentOrder toEntity(PaymentOrderPO po) {
        return PaymentOrder.builder()
                .id(po.getId())
                .orderId(po.getOrderId())
                .paymentNo(po.getPaymentNo())
                .payForm(po.getPayForm())
                .payUrl(po.getPayUrl())
                .channel(po.getChannel())
                .amount(po.getAmount())
                .subject(po.getSubject())
                .status(po.getStatus())
                .channelOrderNo(po.getChannelOrderNo())
                .channelResponse(po.getChannelResponse())
                .callbackTime(po.getCallbackTime())
                .createTime(po.getCreateTime())
                .updateTime(po.getUpdateTime())
                .build();
    }

    private PaymentOrderPO toPO(PaymentOrder paymentOrder) {
        PaymentOrderPO po = new PaymentOrderPO();
        po.setId(paymentOrder.getId());
        po.setOrderId(paymentOrder.getOrderId());
        po.setPaymentNo(paymentOrder.getPaymentNo());
        po.setPayForm(paymentOrder.getPayForm());
        po.setPayUrl(paymentOrder.getPayUrl());
        po.setChannel(paymentOrder.getChannel());
        po.setAmount(paymentOrder.getAmount());
        po.setSubject(paymentOrder.getSubject());
        po.setStatus(paymentOrder.getStatus());
        po.setChannelOrderNo(paymentOrder.getChannelOrderNo());
        po.setChannelResponse(paymentOrder.getChannelResponse());
        po.setCallbackTime(paymentOrder.getCallbackTime());
        po.setCreateTime(paymentOrder.getCreateTime());
        po.setUpdateTime(paymentOrder.getUpdateTime());
        return po;
    }
}
