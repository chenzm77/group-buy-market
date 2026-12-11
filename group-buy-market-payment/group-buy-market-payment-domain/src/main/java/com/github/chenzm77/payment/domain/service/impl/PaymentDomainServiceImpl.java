package com.github.chenzm77.payment.domain.service.impl;

import com.github.chenzm77.payment.domain.acl.OrderProvider;
import com.github.chenzm77.payment.domain.acl.PayChannelProvider;
import com.github.chenzm77.payment.domain.payment.model.PayNotifyResult;
import com.github.chenzm77.payment.domain.payment.model.aggregate.PaymentOrder;
import com.github.chenzm77.payment.domain.payment.repository.PaymentOrderRepository;
import com.github.chenzm77.payment.domain.service.PaymentDomainService;
import com.github.chenzm77.payment.types.common.Constants;
import com.github.chenzm77.payment.types.enums.ResponseCode;
import com.github.chenzm77.common.exception.AppException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import jakarta.annotation.Resource;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
public class PaymentDomainServiceImpl implements PaymentDomainService {

    @Resource
    private PaymentOrderRepository paymentOrderRepository;
    @Resource
    private OrderProvider orderProvider;
    @Resource
    private PayChannelProvider payChannelProvider;

    @Override
    public PaymentOrder getByOrderId(Long orderId) {
        log.debug("event=payment.query_by_order orderId={}", orderId);
        return paymentOrderRepository.findByOrderId(orderId);
    }

    @Override
    public PaymentOrder getByPaymentNo(String paymentNo) {
        PaymentOrder paymentOrder = paymentOrderRepository.findByPaymentNo(paymentNo);
        if (paymentOrder == null) {
            throw new AppException(
                    ResponseCode.PAYMENT_NOT_FOUND.getCode(),
                    ResponseCode.PAYMENT_NOT_FOUND.getInfo(),
                    ResponseCode.PAYMENT_NOT_FOUND.getCategory());
        }
        return paymentOrder;
    }

    @Override
    public PaymentOrder getUserPayment(Long orderId, String paymentNo, Long userId) {
        PaymentOrder payment = paymentNo != null ? getByPaymentNo(paymentNo) : getByOrderId(orderId);
        if (payment == null) {
            throw new AppException(ResponseCode.PAYMENT_NOT_FOUND.getCode(),
                    ResponseCode.PAYMENT_NOT_FOUND.getInfo(), ResponseCode.PAYMENT_NOT_FOUND.getCategory());
        }
        OrderProvider.OrderInfo order = orderProvider.getOrderInfo(payment.getOrderId());
        if (userId == null || !userId.equals(order.getUserId())) {
            log.warn("event=payment.query.denied orderId={} userId={}", payment.getOrderId(), userId);
            throw new AppException(ResponseCode.PAYMENT_ACCESS_DENIED.getCode(),
                    ResponseCode.PAYMENT_ACCESS_DENIED.getInfo(), ResponseCode.PAYMENT_ACCESS_DENIED.getCategory());
        }
        return payment;
    }

    @Override
    public PaymentOrder createPayment(Long orderId, String channel, Long userId) {
        // 1. 校验订单
        OrderProvider.OrderInfo orderInfo = orderProvider.getOrderInfo(orderId);
        if (!orderInfo.getUserId().equals(userId)) {
            throw new AppException(
                    ResponseCode.INVALID_PARAMETER.getCode(),
                    "无权为该订单发起支付",
                    ResponseCode.INVALID_PARAMETER.getCategory());
        }
        if (!"CREATED".equals(orderInfo.getStatus())) {
            throw new AppException(
                    ResponseCode.ORDER_STATUS_INVALID.getCode(),
                    "订单当前状态不可支付",
                    ResponseCode.ORDER_STATUS_INVALID.getCategory());
        }

        Long deadline = orderInfo.getPaymentDeadlineAt();
        if (deadline == null || System.currentTimeMillis() >= deadline) {
            throw new AppException(ResponseCode.ORDER_STATUS_INVALID.getCode(),
                    "订单支付时间已截止", ResponseCode.ORDER_STATUS_INVALID.getCategory());
        }

        // 2. 幂等
        PaymentOrder existing = paymentOrderRepository.findByOrderId(orderId);
        if (existing != null) {
            log.debug("event=payment.create.reused orderId={}", orderId);
            return existing;
        }

        // 2.1 v2.1：支付金额读取订单权威 payableAmount，金额必须为正数
        Long payableAmount = orderInfo.getPayableAmount();
        if (payableAmount == null || payableAmount <= 0) {
            throw new AppException(
                    ResponseCode.INVALID_PARAMETER.getCode(),
                    "订单应付金额必须大于 0",
                    ResponseCode.INVALID_PARAMETER.getCategory());
        }

        // 3. 创建支付单
        String paymentNo = UUID.randomUUID().toString().replace("-", "");
        PaymentOrder paymentOrder = PaymentOrder.init(
                orderId, paymentNo, channel == null ? Constants.PaymentChannel.ALIPAY : channel,
                payableAmount, buildSubject(orderId));
        paymentOrderRepository.save(paymentOrder);
        PaymentOrder saved = paymentOrderRepository.findByPaymentNo(paymentOrder.getPaymentNo());

        // 4. 调用支付宝 pagePay
        PayChannelProvider.PagePayResult pagePayResult = payChannelProvider.pagePay(
                saved.getPaymentNo(), saved.getAmount(), saved.getSubject(), saved.getSubject(), deadline);

        // 5. 标记 PAYING
        saved.paying(pagePayResult.getPayForm(), pagePayResult.getPayUrl());
        saved.setChannelResponse(pagePayResult.getRawResponse());
        paymentOrderRepository.update(saved);
        log.info("event=payment.paying.staged orderId={} paymentId={}", orderId, saved.getId());
        return paymentOrderRepository.findByPaymentNo(saved.getPaymentNo());
    }

    @Override
    public PayNotifyResult handleAlipayNotify(Map<String, String> params) {
        // 1. 验签
        PayChannelProvider.NotifyVerifyResult verifyResult = payChannelProvider.verifyNotify(params);
        if (!verifyResult.isSuccess()) {
            log.warn("event=payment.callback.rejected reason=signature_verification_failed");
            throw new AppException(
                    ResponseCode.ALIPAY_VERIFY_FAILED.getCode(),
                    ResponseCode.ALIPAY_VERIFY_FAILED.getInfo(),
                    ResponseCode.ALIPAY_VERIFY_FAILED.getCategory());
        }
        if (!Constants.TradeStatus.TRADE_SUCCESS.equals(verifyResult.getTradeStatus())
                && !Constants.TradeStatus.TRADE_FINISHED.equals(verifyResult.getTradeStatus())) {
            log.debug("event=payment.callback.ignored reason=non_success_trade_status");
            return PayNotifyResult.builder().paymentOrder(null).statusChanged(false).build();
        }

        // 2. 查支付单 + 金额校验
        PaymentOrder paymentOrder = getByPaymentNo(verifyResult.getPaymentNo());
        if (!toYuan(paymentOrder.getAmount()).equals(verifyResult.getTotalAmountYuan())) {
            log.warn("event=payment.callback.rejected reason=amount_mismatch orderId={} paymentId={}",
                    paymentOrder.getOrderId(), paymentOrder.getId());
            throw new AppException(
                    ResponseCode.AMOUNT_NOT_MATCH.getCode(),
                    ResponseCode.AMOUNT_NOT_MATCH.getInfo(),
                    ResponseCode.AMOUNT_NOT_MATCH.getCategory());
        }

        // 3. 幂等：已成功不再重复处理
        if (paymentOrder.isSuccess()) {
            log.debug("event=payment.callback.reused orderId={} paymentId={}", paymentOrder.getOrderId(), paymentOrder.getId());
            return PayNotifyResult.builder().paymentOrder(paymentOrder).statusChanged(false).build();
        }

        // 4. CAS PAYING → SUCCESS
        int updated = paymentOrderRepository.casUpdateStatus(
                paymentOrder.getId(), Constants.PaymentStatus.PAYING, Constants.PaymentStatus.SUCCESS);
        if (updated != 1) {
            log.debug("event=payment.callback.cas_not_applied orderId={} paymentId={}", paymentOrder.getOrderId(), paymentOrder.getId());
            return PayNotifyResult.builder()
                    .paymentOrder(paymentOrderRepository.findByPaymentNo(verifyResult.getPaymentNo()))
                    .statusChanged(false).build();
        }
        paymentOrder.success(verifyResult.getChannelOrderNo(), verifyResult.getRawResponse());
        paymentOrderRepository.update(paymentOrder);
        PaymentOrder latest = paymentOrderRepository.findByPaymentNo(verifyResult.getPaymentNo());
        log.info("event=payment.succeeded.staged orderId={} paymentId={}", paymentOrder.getOrderId(), paymentOrder.getId());
        return PayNotifyResult.builder().paymentOrder(latest).statusChanged(true).paidAt(verifyResult.getPaidAt()).build();
    }

    @Override
    public PaymentOrder refundPayment(Long orderId, String refundNo, String refundReason) {
        // 1. 标记 REFUNDING
        PaymentOrder paymentOrder = getByOrderId(orderId);
        if (paymentOrder == null) {
            throw new AppException(
                    ResponseCode.PAYMENT_NOT_FOUND.getCode(),
                    ResponseCode.PAYMENT_NOT_FOUND.getInfo(),
                    ResponseCode.PAYMENT_NOT_FOUND.getCategory());
        }
        if (paymentOrder.isRefunded()) {
            log.debug("event=payment.refund.reused orderId={} paymentId={}", orderId, paymentOrder.getId());
            return paymentOrder;
        }
        int updated = paymentOrderRepository.casUpdateStatus(
                paymentOrder.getId(), Constants.PaymentStatus.SUCCESS, Constants.PaymentStatus.REFUNDING);
        if (updated != 1) {
            return paymentOrderRepository.findByPaymentNo(paymentOrder.getPaymentNo());
        }
        paymentOrder.refunding();
        paymentOrderRepository.update(paymentOrder);
        paymentOrder = paymentOrderRepository.findByPaymentNo(paymentOrder.getPaymentNo());

        // 2. 调用支付宝退款
        PayChannelProvider.RefundResult refundResult = payChannelProvider.refund(
                paymentOrder.getPaymentNo(), paymentOrder.getChannelOrderNo(), paymentOrder.getAmount(),
                refundNo, refundReason);
        if (!refundResult.isSuccess()) {
            log.warn("event=payment.refund.channel_rejected orderId={} paymentId={}", orderId, paymentOrder.getId());
            throw new AppException(
                    ResponseCode.CHANNEL_CALL_FAILED.getCode(),
                    "支付宝退款失败",
                    ResponseCode.CHANNEL_CALL_FAILED.getCategory());
        }

        // 3. 标记 REFUNDED
        paymentOrder.refunded(refundResult.getRawResponse());
        paymentOrderRepository.update(paymentOrder);
        log.info("event=payment.refunded.staged orderId={} paymentId={}", orderId, paymentOrder.getId());
        return paymentOrderRepository.findByPaymentNo(paymentOrder.getPaymentNo());
    }

    @Override
    public PaymentOrder markPaying(Long orderId, String payForm, String payUrl, String rawResponse) {
        PaymentOrder paymentOrder = paymentOrderRepository.findByOrderId(orderId);
        if (paymentOrder == null) {
            throw new AppException(
                    ResponseCode.PAYMENT_NOT_FOUND.getCode(),
                    ResponseCode.PAYMENT_NOT_FOUND.getInfo(),
                    ResponseCode.PAYMENT_NOT_FOUND.getCategory());
        }
        paymentOrder.paying(payForm, payUrl);
        paymentOrder.setChannelResponse(rawResponse);
        paymentOrderRepository.update(paymentOrder);
        log.info("event=payment.paying.staged orderId={} paymentId={}", orderId, paymentOrder.getId());
        return paymentOrderRepository.findByPaymentNo(paymentOrder.getPaymentNo());
    }

    @Override
    public PaymentOrder markRefunded(Long orderId, String rawResponse) {
        PaymentOrder paymentOrder = paymentOrderRepository.findByOrderId(orderId);
        if (paymentOrder == null) {
            throw new AppException(
                    ResponseCode.PAYMENT_NOT_FOUND.getCode(),
                    ResponseCode.PAYMENT_NOT_FOUND.getInfo(),
                    ResponseCode.PAYMENT_NOT_FOUND.getCategory());
        }
        paymentOrder.refunded(rawResponse);
        paymentOrderRepository.update(paymentOrder);
        log.info("event=payment.refunded.staged orderId={} paymentId={}", orderId, paymentOrder.getId());
        return paymentOrderRepository.findByPaymentNo(paymentOrder.getPaymentNo());
    }

    private String buildSubject(Long orderId) {
        return "group-buy-market-order-" + orderId;
    }

    private String toYuan(Long fen) {
        return BigDecimal.valueOf(fen)
                .divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP)
                .toPlainString();
    }
}
