package com.github.chenzm77.payment.app.service;

import com.github.chenzm77.payment.api.dto.CreatePaymentCommandDTO;
import com.github.chenzm77.payment.api.dto.CreatePaymentResponseDTO;
import com.github.chenzm77.payment.api.dto.PaymentDTO;
import com.github.chenzm77.payment.api.dto.QueryPaymentRequestDTO;
import com.github.chenzm77.payment.api.dto.RefundPaymentCommandDTO;
import com.github.chenzm77.payment.api.dto.RefundPaymentResponseDTO;
import com.github.chenzm77.payment.domain.acl.OrderProvider;
import com.github.chenzm77.payment.domain.acl.PayChannelProvider;
import com.github.chenzm77.payment.domain.event.DomainEventPublisher;
import com.github.chenzm77.payment.domain.event.PaymentSuccessEvent;
import com.github.chenzm77.payment.domain.payment.model.aggregate.PaymentOrder;
import com.github.chenzm77.payment.domain.service.PaymentDomainService;
import com.github.chenzm77.payment.types.common.Constants;
import com.github.chenzm77.payment.types.enums.ResponseCode;
import com.github.chenzm77.payment.types.exception.AppException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.annotation.Resource;
import java.util.Map;
import java.util.UUID;

@Service
public class PaymentApplicationService {

    @Resource
    private PaymentDomainService paymentDomainService;
    @Resource
    private OrderProvider orderProvider;
    @Resource
    private PayChannelProvider payChannelProvider;
    @Resource
    private DomainEventPublisher domainEventPublisher;

    @Transactional
    public CreatePaymentResponseDTO createPayment(CreatePaymentCommandDTO request) {
        OrderProvider.OrderInfo orderInfo = orderProvider.getOrderInfo(request.getOrderId());
        if (!orderInfo.getUserId().equals(request.getUserId())) {
            throw new AppException(ResponseCode.INVALID_PARAMETER.getCode(), "无权为该订单发起支付");
        }
        if (!"CREATED".equals(orderInfo.getStatus())) {
            throw new AppException(ResponseCode.ORDER_STATUS_INVALID.getCode(), "订单当前状态不可支付");
        }

        PaymentOrder existing = paymentDomainService.getByOrderId(request.getOrderId());
        if (existing != null) {
            return toCreateResponse(existing);
        }

        String paymentNo = UUID.randomUUID().toString().replace("-", "");
        PaymentOrder paymentOrder = PaymentOrder.init(
                orderInfo.getOrderId(),
                paymentNo,
                request.getChannel() == null ? Constants.PaymentChannel.ALIPAY : request.getChannel(),
                orderInfo.getAmount(),
                buildSubject(orderInfo.getOrderId()));
        PaymentOrder saved = paymentDomainService.save(paymentOrder);

        PayChannelProvider.PagePayResult pagePayResult = payChannelProvider.pagePay(
                saved.getPaymentNo(), saved.getAmount(), saved.getSubject(), saved.getSubject(), "15m");

        saved.paying(pagePayResult.getPayForm(), pagePayResult.getPayUrl());
        paymentDomainService.markPaying(saved.getOrderId(), pagePayResult.getPayForm(), pagePayResult.getPayUrl(), pagePayResult.getRawResponse());
        PaymentOrder latest = paymentDomainService.getByPaymentNo(saved.getPaymentNo());
        return toCreateResponse(latest);
    }

    @Transactional
    public String handleAlipayNotify(Map<String, String> params) {
        PayChannelProvider.NotifyVerifyResult verifyResult = payChannelProvider.verifyNotify(params);
        if (!verifyResult.isSuccess()) {
            throw new AppException(ResponseCode.ALIPAY_VERIFY_FAILED.getCode(), ResponseCode.ALIPAY_VERIFY_FAILED.getInfo());
        }
        if (!Constants.TradeStatus.TRADE_SUCCESS.equals(verifyResult.getTradeStatus())
                && !Constants.TradeStatus.TRADE_FINISHED.equals(verifyResult.getTradeStatus())) {
            return "success";
        }

        PaymentOrder paymentOrder = paymentDomainService.getByPaymentNo(verifyResult.getPaymentNo());
        if (!toYuan(paymentOrder.getAmount()).equals(verifyResult.getTotalAmountYuan())) {
            throw new AppException(ResponseCode.AMOUNT_NOT_MATCH.getCode(), ResponseCode.AMOUNT_NOT_MATCH.getInfo());
        }
        PaymentOrder latest = paymentDomainService.handlePaySuccess(
                verifyResult.getPaymentNo(), verifyResult.getChannelOrderNo(), verifyResult.getRawResponse());
        if (latest.isSuccess()) {
            domainEventPublisher.publish(new PaymentSuccessEvent(latest.getOrderId(), latest.getPaymentNo()));
        }
        return "success";
    }

    @Transactional
    public RefundPaymentResponseDTO refundPayment(RefundPaymentCommandDTO request) {
        PaymentOrder paymentOrder = paymentDomainService.markRefunding(request.getRefundNo(), request.getOrderId());
        if (paymentOrder.isRefunded()) {
            return toRefundResponse(paymentOrder);
        }
        PayChannelProvider.RefundResult refundResult = payChannelProvider.refund(
                paymentOrder.getPaymentNo(), paymentOrder.getChannelOrderNo(), paymentOrder.getAmount(),
                request.getRefundNo(), request.getRefundReason());
        if (!refundResult.isSuccess()) {
            throw new AppException(ResponseCode.CHANNEL_CALL_FAILED.getCode(), "支付宝退款失败");
        }
        paymentOrder.refunded(refundResult.getRawResponse());
        PaymentOrder latest = paymentDomainService.markRefunded(paymentOrder.getOrderId(), refundResult.getRawResponse());
        return toRefundResponse(latest);
    }

    public PaymentDTO queryPayment(QueryPaymentRequestDTO request) {
        PaymentOrder paymentOrder = request.getPaymentNo() != null
                ? paymentDomainService.getByPaymentNo(request.getPaymentNo())
                : paymentDomainService.getByOrderId(request.getOrderId());
        if (paymentOrder == null) {
            throw new AppException(ResponseCode.PAYMENT_NOT_FOUND.getCode(), ResponseCode.PAYMENT_NOT_FOUND.getInfo());
        }
        return toPaymentDTO(paymentOrder);
    }

    private CreatePaymentResponseDTO toCreateResponse(PaymentOrder paymentOrder) {
        return CreatePaymentResponseDTO.builder()
                .paymentId(paymentOrder.getId())
                .orderId(paymentOrder.getOrderId())
                .paymentNo(paymentOrder.getPaymentNo())
                .channel(paymentOrder.getChannel())
                .status(paymentOrder.getStatus())
                .payForm(paymentOrder.getPayForm())
                .payUrl(paymentOrder.getPayUrl())
                .build();
    }

    private RefundPaymentResponseDTO toRefundResponse(PaymentOrder paymentOrder) {
        return RefundPaymentResponseDTO.builder()
                .paymentId(paymentOrder.getId())
                .orderId(paymentOrder.getOrderId())
                .paymentNo(paymentOrder.getPaymentNo())
                .status(paymentOrder.getStatus())
                .channelOrderNo(paymentOrder.getChannelOrderNo())
                .build();
    }

    private PaymentDTO toPaymentDTO(PaymentOrder paymentOrder) {
        return PaymentDTO.builder()
                .paymentId(paymentOrder.getId())
                .orderId(paymentOrder.getOrderId())
                .paymentNo(paymentOrder.getPaymentNo())
                .channel(paymentOrder.getChannel())
                .amount(paymentOrder.getAmount())
                .subject(paymentOrder.getSubject())
                .payForm(paymentOrder.getPayForm())
                .payUrl(paymentOrder.getPayUrl())
                .status(paymentOrder.getStatus())
                .channelOrderNo(paymentOrder.getChannelOrderNo())
                .channelResponse(paymentOrder.getChannelResponse())
                .callbackTime(paymentOrder.getCallbackTime())
                .createTime(paymentOrder.getCreateTime())
                .updateTime(paymentOrder.getUpdateTime())
                .build();
    }

    private String buildSubject(Long orderId) {
        return "group-buy-market-order-" + orderId;
    }

    private String toYuan(Long fen) {
        return java.math.BigDecimal.valueOf(fen)
                .divide(java.math.BigDecimal.valueOf(100), 2, java.math.RoundingMode.HALF_UP)
                .toPlainString();
    }
}
