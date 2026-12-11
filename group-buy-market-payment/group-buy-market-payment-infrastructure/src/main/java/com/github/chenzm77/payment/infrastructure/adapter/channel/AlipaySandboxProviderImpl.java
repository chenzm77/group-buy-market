package com.github.chenzm77.payment.infrastructure.adapter.channel;

import com.alibaba.fastjson.JSON;
import com.alipay.api.AlipayApiException;
import com.alipay.api.AlipayClient;
import com.alipay.api.domain.AlipayTradePagePayModel;
import com.alipay.api.request.AlipayTradePagePayRequest;
import com.alipay.api.request.AlipayTradeRefundRequest;
import com.alipay.api.response.AlipayTradePagePayResponse;
import com.alipay.api.response.AlipayTradeRefundResponse;
import com.alipay.api.internal.util.AlipaySignature;
import com.github.chenzm77.payment.domain.acl.PayChannelProvider;
import com.github.chenzm77.payment.app.config.AlipaySandboxProperties;
import com.github.chenzm77.payment.types.enums.ResponseCode;
import com.github.chenzm77.common.exception.AppException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import jakarta.annotation.Resource;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.HashMap;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Map;

@Slf4j
@Component
public class AlipaySandboxProviderImpl implements PayChannelProvider {
    private static final ZoneId CHANNEL_ZONE = ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter CHANNEL_TIME = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss");


    @Resource
    private AlipayClient alipayClient;
    @Resource
    private AlipaySandboxProperties properties;

    @Override
    public PagePayResult pagePay(String paymentNo, Long amountFen, String subject, String body, long deadlineAt) {
        try {
            AlipayTradePagePayRequest request = new AlipayTradePagePayRequest();
            request.setNotifyUrl(properties.getNotifyUrl());
            request.setReturnUrl(properties.getReturnUrl());

            AlipayTradePagePayModel model = new AlipayTradePagePayModel();
            model.setOutTradeNo(paymentNo);
            model.setProductCode("FAST_INSTANT_TRADE_PAY");
            model.setTotalAmount(toYuan(amountFen));
            model.setSubject(subject);
            model.setBody(body);
            model.setTimeExpire(CHANNEL_TIME.format(Instant.ofEpochMilli(deadlineAt).atZone(CHANNEL_ZONE)));
            request.setBizModel(model);

            AlipayTradePagePayResponse response = alipayClient.pageExecute(request);
            if (!response.isSuccess()) {
                log.warn("event=payment.page_pay.channel_rejected paymentNo={} channelCode={}", paymentNo, response.getCode());
                throw new AppException(
                        ResponseCode.CHANNEL_CALL_FAILED.getCode(),
                        response.getSubMsg(),
                        ResponseCode.CHANNEL_CALL_FAILED.getCategory());
            }
            return new PagePayResult(response.getBody(), null, JSON.toJSONString(response));
        } catch (AlipayApiException e) {
            log.warn("event=payment.channel.call_failed exceptionType={}", e.getClass().getSimpleName());
            throw new AppException(
                    ResponseCode.CHANNEL_CALL_FAILED.getCode(),
                    e.getMessage(),
                    ResponseCode.CHANNEL_CALL_FAILED.getCategory());
        }
    }

    @Override
    public NotifyVerifyResult verifyNotify(Map<String, String> params) {
        try {
            boolean verify = AlipaySignature.rsaCheckV1(
                    params,
                    properties.getAlipayPublicKey(),
                    properties.getCharset(),
                    properties.getSignType());
            if (!verify) {
                return new NotifyVerifyResult(false, null, null, null, null, JSON.toJSONString(params));
            }
            if (!properties.getAppId().equals(params.get("app_id"))) {
                return new NotifyVerifyResult(false, null, null, null, null, JSON.toJSONString(params));
            }
            if (properties.getSellerId() != null && !properties.getSellerId().equals(params.get("seller_id"))) {
                return new NotifyVerifyResult(false, null, null, null, null, JSON.toJSONString(params));
            }
            String paymentTime = params.get("gmt_payment");
            Long paidAt = paymentTime == null || paymentTime.isBlank() ? null
                    : LocalDateTime.parse(paymentTime, CHANNEL_TIME).atZone(CHANNEL_ZONE).toInstant().toEpochMilli();
            return new NotifyVerifyResult(
                    true,
                    params.get("out_trade_no"),
                    params.get("trade_no"),
                    params.get("trade_status"),
                    params.get("total_amount"),
                    JSON.toJSONString(new HashMap<>(params)), paidAt
            );
        } catch (AlipayApiException e) {
            log.warn("event=payment.channel.call_failed exceptionType={}", e.getClass().getSimpleName());
            throw new AppException(
                    ResponseCode.ALIPAY_VERIFY_FAILED.getCode(),
                    e.getMessage(),
                    ResponseCode.ALIPAY_VERIFY_FAILED.getCategory());
        }
    }

    @Override
    public RefundResult refund(String paymentNo, String channelOrderNo, Long amountFen, String refundNo, String refundReason) {
        try {
            AlipayTradeRefundRequest request = new AlipayTradeRefundRequest();
            Map<String, String> biz = new HashMap<>();
            biz.put("out_trade_no", paymentNo);
            biz.put("refund_amount", toYuan(amountFen));
            biz.put("refund_reason", refundReason);
            biz.put("out_request_no", refundNo);
            if (channelOrderNo != null) {
                biz.put("trade_no", channelOrderNo);
            }
            request.setBizContent(JSON.toJSONString(biz));
            AlipayTradeRefundResponse response = alipayClient.execute(request);
            boolean success = response.isSuccess() && "10000".equals(response.getCode());
            return new RefundResult(success, JSON.toJSONString(response));
        } catch (AlipayApiException e) {
            log.warn("event=payment.channel.call_failed exceptionType={}", e.getClass().getSimpleName());
            throw new AppException(
                    ResponseCode.CHANNEL_CALL_FAILED.getCode(),
                    e.getMessage(),
                    ResponseCode.CHANNEL_CALL_FAILED.getCategory());
        }
    }

    private String toYuan(Long fen) {
        return BigDecimal.valueOf(fen)
                .divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP)
                .toPlainString();
    }
}
