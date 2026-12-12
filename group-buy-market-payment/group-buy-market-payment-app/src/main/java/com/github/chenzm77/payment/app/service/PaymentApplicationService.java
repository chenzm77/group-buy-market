package com.github.chenzm77.payment.app.service;

import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.payment.api.dto.AlipayNotifyCommandDTO;
import com.github.chenzm77.payment.api.dto.CreatePaymentCommandDTO;
import com.github.chenzm77.payment.api.dto.CreatePaymentResponseDTO;
import com.github.chenzm77.payment.api.dto.PaymentDTO;
import com.github.chenzm77.payment.api.dto.QueryPaymentRequestDTO;
import com.github.chenzm77.payment.app.acl.OrderProvider;
import com.github.chenzm77.payment.app.acl.PayChannelProvider;
import com.github.chenzm77.payment.domain.payment.model.aggregate.PaymentOrder;
import com.github.chenzm77.payment.domain.payment.repository.PaymentOrderRepository;
import com.github.chenzm77.payment.types.enums.ResponseCode;
import java.util.Objects;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import static com.github.chenzm77.payment.types.common.Constants.PaymentChannel.ALIPAY;

@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentApplicationService {
    private static final long FIRST_QUERY_DELAY_MS = 30_000;

    private final OrderProvider orders;
    private final PayChannelProvider channel;
    private final PaymentOrderRepository payments;
    private final PaymentTransactions transactions;

    public CreatePaymentResponseDTO createPayment(CreatePaymentCommandDTO request, Long userId) {
        if (request.getOrderId() == null || (request.getChannel() != null && !ALIPAY.equals(request.getChannel()))) {
            throw failure(ResponseCode.INVALID_PARAMETER, "当前仅支持支付宝支付");
        }
        var order = orders.getOrderInfo(request.getOrderId());
        assertOwner(order, userId);
        PaymentOrder existing = payments.findByOrderId(request.getOrderId());
        if (existing != null && existing.getPaidAt() != null) return createResponse(existing);
        Long deadline = order.getPaymentDeadlineAt();
        long now = System.currentTimeMillis();
        if (!"CREATED".equals(order.getStatus()) || deadline == null || now >= deadline) {
            throw failure(ResponseCode.ORDER_STATUS_INVALID, "订单当前不可支付或已超时");
        }
        if (existing != null) return createResponse(existing);

        Long amount = order.getPayableAmount();
        if (amount == null || amount <= 0) throw failure(ResponseCode.INVALID_PARAMETER, "订单应付金额必须大于 0");
        String paymentNo = UUID.randomUUID().toString().replace("-", "");
        String subject = "group-buy-market-order-" + request.getOrderId();
        var payment = PaymentOrder.init(request.getOrderId(), paymentNo, ALIPAY, amount, subject);
        var page = channel.pagePay(paymentNo, amount, subject, deadline);
        if (System.currentTimeMillis() >= deadline) throw failure(ResponseCode.ORDER_STATUS_INVALID, "订单已超时");
        payment.paying(page.payForm(), page.payUrl());
        payment.setPaymentDeadlineAt(deadline);
        payment.setNextQueryAt(Math.min(deadline, now + FIRST_QUERY_DELAY_MS));
        PaymentOrder stored = payments.saveOrGet(payment);
        // 关单命令可能在支付单插入前就已消费。首次交付表单前再核对一次订单。
        if (stored.isPaying() && !canPay(orders.getOrderInfo(stored.getOrderId()))) {
            transactions.requestClose(stored.getOrderId());
            throw failure(ResponseCode.ORDER_STATUS_INVALID, "订单已不可支付");
        }
        log.info("event=payment.create.completed orderId={} paymentId={}", stored.getOrderId(), stored.getId());
        return createResponse(stored);
    }

    public String handleAlipayNotify(AlipayNotifyCommandDTO request) {
        PayChannelProvider.TradeResult result;
        try {
            result = channel.verifyNotify(request.getParams());
        } catch (AppException failure) {
            log.warn("event=payment.callback.rejected reason=signature_verification_failed");
            throw failure;
        }
        if (result.status() != PayChannelProvider.TradeStatus.PAID) return "success";
        if (result.paymentNo() == null || result.paymentNo().isBlank()) throw failure(ResponseCode.INVALID_PARAMETER);
        PaymentOrder payment = payments.findByPaymentNo(result.paymentNo());
        if (payment == null) throw failure(ResponseCode.PAYMENT_NOT_FOUND);
        if (result.paidAt() == null && payment.getPaidAt() == null) {
            // 采用渠道付款时间。缺失时由交易查询补齐，保留通知重试能力。
            var queried = channel.queryTrade(payment.getPaymentNo());
            if (queried.status() != PayChannelProvider.TradeStatus.PAID || queried.paidAt() == null
                    || !Objects.equals(result.channelOrderNo(), queried.channelOrderNo())) {
                throw failure(ResponseCode.CHANNEL_CALL_FAILED);
            }
            result = new PayChannelProvider.TradeResult(result.status(), result.paymentNo(),
                    result.channelOrderNo(), result.amount(), queried.paidAt(), result.evidence());
        }
        transactions.confirmPayment(payment.getOrderId(), result, true);
        return "success";
    }

    public PaymentDTO queryPayment(QueryPaymentRequestDTO request, Long userId) {
        PaymentOrder payment = request.getPaymentNo() == null
                ? payments.findByOrderId(request.getOrderId()) : payments.findByPaymentNo(request.getPaymentNo());
        if (payment == null) throw failure(ResponseCode.PAYMENT_NOT_FOUND);
        var order = orders.getOrderInfo(payment.getOrderId());
        assertOwner(order, userId);
        var detail = PaymentDTO.builder().paymentId(payment.getId()).orderId(payment.getOrderId())
                .paymentNo(payment.getPaymentNo()).channel(payment.getChannel()).amount(payment.getAmount())
                .subject(payment.getSubject()).status(payment.getStatus()).channelOrderNo(payment.getChannelOrderNo())
                .paidAt(payment.getPaidAt()).callbackTime(payment.getCallbackTime())
                .createTime(payment.getCreateTime()).updateTime(payment.getUpdateTime());
        if (payment.isPaying() && canPay(order)) detail.payForm(payment.getPayForm()).payUrl(payment.getPayUrl());
        return detail.build();
    }

    private boolean canPay(OrderProvider.OrderInfo order) {
        return order != null && "CREATED".equals(order.getStatus()) && order.getPaymentDeadlineAt() != null
                && System.currentTimeMillis() < order.getPaymentDeadlineAt();
    }

    private void assertOwner(OrderProvider.OrderInfo order, Long userId) {
        if (order == null || userId == null || !userId.equals(order.getUserId())) {
            throw failure(ResponseCode.PAYMENT_ACCESS_DENIED);
        }
    }

    private CreatePaymentResponseDTO createResponse(PaymentOrder payment) {
        var response = CreatePaymentResponseDTO.builder().paymentId(payment.getId()).orderId(payment.getOrderId())
                .paymentNo(payment.getPaymentNo()).channel(payment.getChannel()).status(payment.getStatus());
        if (payment.isPaying()) response.payForm(payment.getPayForm()).payUrl(payment.getPayUrl());
        return response.build();
    }

    static AppException failure(ResponseCode code) {
        return failure(code, code.getInfo());
    }

    private static AppException failure(ResponseCode code, String message) {
        return new AppException(code.getCode(), message, code.getCategory());
    }
}
