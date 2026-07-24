package com.github.chenzm77.payment.domain.service.impl;

import com.github.chenzm77.payment.domain.payment.model.aggregate.PaymentOrder;
import com.github.chenzm77.payment.domain.payment.repository.PaymentOrderRepository;
import com.github.chenzm77.payment.domain.service.PaymentDomainService;
import com.github.chenzm77.payment.types.common.Constants;
import com.github.chenzm77.payment.types.enums.ResponseCode;
import com.github.chenzm77.payment.types.exception.AppException;
import org.springframework.stereotype.Service;

import javax.annotation.Resource;

@Service
public class PaymentDomainServiceImpl implements PaymentDomainService {

    @Resource
    private PaymentOrderRepository paymentOrderRepository;

    @Override
    public PaymentOrder getByOrderId(Long orderId) {
        return paymentOrderRepository.findByOrderId(orderId);
    }

    @Override
    public PaymentOrder getByPaymentNo(String paymentNo) {
        PaymentOrder paymentOrder = paymentOrderRepository.findByPaymentNo(paymentNo);
        if (paymentOrder == null) {
            throw new AppException(ResponseCode.PAYMENT_NOT_FOUND.getCode(), ResponseCode.PAYMENT_NOT_FOUND.getInfo());
        }
        return paymentOrder;
    }

    @Override
    public PaymentOrder save(PaymentOrder paymentOrder) {
        paymentOrderRepository.save(paymentOrder);
        return paymentOrderRepository.findByOrderId(paymentOrder.getOrderId());
    }

    @Override
    public PaymentOrder markPaying(Long paymentId, String payForm, String payUrl, String rawResponse) {
        PaymentOrder paymentOrder = paymentOrderRepository.findByOrderId(paymentId);
        if (paymentOrder == null) {
            throw new AppException(ResponseCode.PAYMENT_NOT_FOUND.getCode(), ResponseCode.PAYMENT_NOT_FOUND.getInfo());
        }
        paymentOrder.paying(payForm, payUrl);
        paymentOrder.setChannelResponse(rawResponse);
        paymentOrderRepository.update(paymentOrder);
        return paymentOrderRepository.findByPaymentNo(paymentOrder.getPaymentNo());
    }

    @Override
    public PaymentOrder handlePaySuccess(String paymentNo, String channelOrderNo, String rawResponse) {
        PaymentOrder paymentOrder = getByPaymentNo(paymentNo);
        if (paymentOrder.isSuccess()) {
            return paymentOrder;
        }
        int updated = paymentOrderRepository.casUpdateStatus(paymentOrder.getId(), Constants.PaymentStatus.PAYING, Constants.PaymentStatus.SUCCESS);
        if (updated != 1) {
            return paymentOrderRepository.findByPaymentNo(paymentNo);
        }
        paymentOrder.success(channelOrderNo, rawResponse);
        paymentOrderRepository.update(paymentOrder);
        return paymentOrderRepository.findByPaymentNo(paymentNo);
    }

    @Override
    public PaymentOrder markRefunding(String refundNo, Long orderId) {
        PaymentOrder paymentOrder = getByOrderId(orderId);
        if (paymentOrder == null) {
            throw new AppException(ResponseCode.PAYMENT_NOT_FOUND.getCode(), ResponseCode.PAYMENT_NOT_FOUND.getInfo());
        }
        if (paymentOrder.isRefunded()) {
            return paymentOrder;
        }
        int updated = paymentOrderRepository.casUpdateStatus(paymentOrder.getId(), Constants.PaymentStatus.SUCCESS, Constants.PaymentStatus.REFUNDING);
        if (updated != 1) {
            return paymentOrderRepository.findByPaymentNo(paymentOrder.getPaymentNo());
        }
        paymentOrder.refunding();
        paymentOrderRepository.update(paymentOrder);
        return paymentOrderRepository.findByPaymentNo(paymentOrder.getPaymentNo());
    }

    @Override
    public PaymentOrder markRefunded(Long paymentId, String rawResponse) {
        PaymentOrder paymentOrder = paymentOrderRepository.findByOrderId(paymentId);
        if (paymentOrder == null) {
            throw new AppException(ResponseCode.PAYMENT_NOT_FOUND.getCode(), ResponseCode.PAYMENT_NOT_FOUND.getInfo());
        }
        paymentOrder.refunded(rawResponse);
        paymentOrderRepository.update(paymentOrder);
        return paymentOrderRepository.findByPaymentNo(paymentOrder.getPaymentNo());
    }
}
