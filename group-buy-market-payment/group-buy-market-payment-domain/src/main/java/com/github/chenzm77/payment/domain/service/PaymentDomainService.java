package com.github.chenzm77.payment.domain.service;

import com.github.chenzm77.payment.domain.payment.model.PayNotifyResult;
import com.github.chenzm77.payment.domain.payment.model.aggregate.PaymentOrder;

import java.util.Map;

public interface PaymentDomainService {

    PaymentOrder getByOrderId(Long orderId);

    PaymentOrder getByPaymentNo(String paymentNo);

    /** 当前用户查询支付单，校验关联订单归属。 */
    PaymentOrder getUserPayment(Long orderId, String paymentNo, Long userId);

    /** 创建支付单 + 调用支付宝 pagePay + 标记 PAYING */
    PaymentOrder createPayment(Long orderId, String channel, Long userId);

    /** 支付宝回调处理：验签 + 金额校验 + CAS 支付成功 */
    PayNotifyResult handleAlipayNotify(Map<String, String> params);

    /** 退款：标记 REFUNDING + 调用支付宝退款 + 标记 REFUNDED */
    PaymentOrder refundPayment(Long orderId, String refundNo, String refundReason);

    /** 标记支付中 */
    PaymentOrder markPaying(Long orderId, String payForm, String payUrl, String rawResponse);

    /** 标记已退款 */
    PaymentOrder markRefunded(Long orderId, String rawResponse);
}
