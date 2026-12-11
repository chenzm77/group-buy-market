package com.github.chenzm77.payment.infrastructure.adapter.channel;

import com.alibaba.fastjson.JSON;
import com.alipay.api.AlipayApiException;
import com.alipay.api.AlipayClient;
import com.alipay.api.AlipayResponse;
import com.alipay.api.domain.AlipayTradePagePayModel;
import com.alipay.api.internal.util.AlipaySignature;
import com.alipay.api.request.AlipayTradeCloseRequest;
import com.alipay.api.request.AlipayTradeFastpayRefundQueryRequest;
import com.alipay.api.request.AlipayTradePagePayRequest;
import com.alipay.api.request.AlipayTradeQueryRequest;
import com.alipay.api.request.AlipayTradeRefundRequest;
import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.payment.app.acl.PayChannelProvider;
import com.github.chenzm77.payment.infrastructure.config.AlipaySandboxProperties;
import com.github.chenzm77.payment.types.enums.ResponseCode;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class AlipaySandboxProviderImpl implements PayChannelProvider {
    private static final ZoneId CHANNEL_ZONE = ZoneId.of("Asia/Shanghai");
    private static final DateTimeFormatter CHANNEL_TIME = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss");

    private final AlipayClient alipayClient;
    private final AlipaySandboxProperties properties;

    @Override
    public PaymentPage pagePay(String paymentNo, long amount, String subject, long deadlineAt) {
        try {
            var request = new AlipayTradePagePayRequest();
            request.setNotifyUrl(properties.getNotifyUrl());
            request.setReturnUrl(properties.getReturnUrl());
            var model = new AlipayTradePagePayModel();
            model.setOutTradeNo(paymentNo);
            model.setProductCode("FAST_INSTANT_TRADE_PAY");
            model.setTotalAmount(toYuan(amount));
            model.setSubject(subject);
            model.setTimeExpire(CHANNEL_TIME.format(Instant.ofEpochMilli(deadlineAt).atZone(CHANNEL_ZONE)));
            request.setBizModel(model);

            var response = alipayClient.pageExecute(request);
            if (response == null || !response.isSuccess() || isBlank(response.getBody())) {
                throw error(ResponseCode.CHANNEL_CALL_FAILED);
            }
            return new PaymentPage(response.getBody(), null);
        } catch (AlipayApiException failure) {
            throw error(ResponseCode.CHANNEL_CALL_FAILED);
        }
    }

    @Override
    public TradeResult verifyNotify(Map<String, String> params) {
        try {
            if (params == null || !AlipaySignature.rsaCheckV1(params, properties.getAlipayPublicKey(),
                    properties.getCharset(), properties.getSignType())
                    || !Objects.equals(properties.getAppId(), params.get("app_id"))
                    || (isBlank(properties.getSellerId()) || !properties.getSellerId().equals(params.get("seller_id")))) {
                throw error(ResponseCode.ALIPAY_VERIFY_FAILED);
            }
        } catch (AlipayApiException failure) {
            throw error(ResponseCode.ALIPAY_VERIFY_FAILED);
        }
        return new TradeResult(tradeStatus(params.get("trade_status")), params.get("out_trade_no"),
                params.get("trade_no"), toFen(params.get("total_amount")), parseTime(params.get("gmt_payment")),
                JSON.toJSONString(params));
    }

    @Override
    public TradeResult queryTrade(String paymentNo) {
        var request = new AlipayTradeQueryRequest();
        request.setBizContent(JSON.toJSONString(Map.of("out_trade_no", paymentNo)));
        try {
            var response = alipayClient.execute(request);
            if (accepted(response) && paymentNo.equals(response.getOutTradeNo())) {
                TradeStatus status = tradeStatus(response.getTradeStatus());
                Long paidAt = time(response.getSendPayDate());
                // 已关闭且带付款时间可能属于渠道侧退款，留待核实资金记录。
                if (status == TradeStatus.CLOSED && paidAt != null) status = TradeStatus.UNKNOWN;
                return new TradeResult(status, paymentNo, response.getTradeNo(),
                        toFen(response.getTotalAmount()), paidAt, response.getBody());
            }
            TradeStatus status = response != null && "ACQ.TRADE_NOT_EXIST".equals(response.getSubCode())
                    ? TradeStatus.NOT_FOUND : TradeStatus.UNKNOWN;
            return new TradeResult(status, paymentNo, null, null, null, null);
        } catch (AlipayApiException failure) {
            throw error(ResponseCode.CHANNEL_CALL_FAILED);
        }
    }

    @Override
    public void closeTrade(String paymentNo) {
        var request = new AlipayTradeCloseRequest();
        request.setBizContent(JSON.toJSONString(Map.of("out_trade_no", paymentNo)));
        try {
            // 关单可能与付款并发，最终结果由紧随其后的交易查询确定。
            alipayClient.execute(request);
        } catch (AlipayApiException failure) {
            throw error(ResponseCode.CHANNEL_CALL_FAILED);
        }
    }

    @Override
    public RefundResult refund(String paymentNo, long amount, String refundNo, String reason) {
        var request = new AlipayTradeRefundRequest();
        Map<String, String> params = new HashMap<>();
        params.put("out_trade_no", paymentNo);
        params.put("refund_amount", toYuan(amount));
        params.put("out_request_no", refundNo);
        if (!isBlank(reason)) {
            int length = Math.min(256, reason.codePointCount(0, reason.length()));
            params.put("refund_reason", reason.substring(0, reason.offsetByCodePoints(0, length)));
        }
        request.setBizContent(JSON.toJSONString(params));
        try {
            var response = alipayClient.execute(request);
            if (accepted(response) && paymentNo.equals(response.getOutTradeNo()) && "Y".equals(response.getFundChange())) {
                return new RefundResult(RefundStatus.SUCCEEDED, toFen(response.getRefundFee()),
                        time(response.getGmtRefundPay()), response.getBody());
            }
            String subCode = response == null ? null : response.getSubCode();
            RefundStatus status = "ACQ.TRADE_HAS_FINISHED".equals(subCode) || "ACQ.REFUND_AMT_NOT_EQUAL_TOTAL".equals(subCode)
                    ? RefundStatus.REJECTED : RefundStatus.UNKNOWN;
            return new RefundResult(status, null, null, subCode);
        } catch (AlipayApiException failure) {
            throw error(ResponseCode.CHANNEL_CALL_FAILED);
        }
    }

    @Override
    public RefundResult queryRefund(String paymentNo, String refundNo) {
        var request = new AlipayTradeFastpayRefundQueryRequest();
        request.setBizContent(JSON.toJSONString(Map.of("out_trade_no", paymentNo, "out_request_no", refundNo)));
        try {
            var response = alipayClient.execute(request);
            if (accepted(response)) {
                if (paymentNo.equals(response.getOutTradeNo()) && refundNo.equals(response.getOutRequestNo())
                        && "REFUND_SUCCESS".equals(response.getRefundStatus())) {
                    return new RefundResult(RefundStatus.SUCCEEDED, toFen(response.getRefundAmount()),
                            time(response.getGmtRefundPay()), response.getBody());
                }
                if (isBlank(response.getRefundStatus()) && isBlank(response.getRefundAmount())) {
                    return new RefundResult(RefundStatus.NOT_FOUND, null, null, null);
                }
            }
            if (response != null && "ACQ.REFUND_NOT_EXIST".equals(response.getSubCode())) {
                return new RefundResult(RefundStatus.NOT_FOUND, null, null, null);
            }
            return new RefundResult(RefundStatus.UNKNOWN, null, null, null);
        } catch (AlipayApiException failure) {
            throw error(ResponseCode.CHANNEL_CALL_FAILED);
        }
    }

    private boolean accepted(AlipayResponse response) {
        return response != null && response.isSuccess() && "10000".equals(response.getCode());
    }

    private TradeStatus tradeStatus(String status) {
        if (status == null) return TradeStatus.UNKNOWN;
        return switch (status) {
            case "TRADE_SUCCESS", "TRADE_FINISHED" -> TradeStatus.PAID;
            case "WAIT_BUYER_PAY" -> TradeStatus.WAITING;
            case "TRADE_CLOSED" -> TradeStatus.CLOSED;
            default -> TradeStatus.UNKNOWN;
        };
    }

    private Long time(Date time) {
        return time == null ? null : time.getTime();
    }

    private Long parseTime(String time) {
        if (isBlank(time)) return null;
        try {
            return LocalDateTime.parse(time, CHANNEL_TIME).atZone(CHANNEL_ZONE).toInstant().toEpochMilli();
        } catch (DateTimeParseException malformedTime) {
            return null;
        }
    }

    private Long toFen(String amount) {
        if (isBlank(amount)) return null;
        try {
            return new BigDecimal(amount).movePointRight(2).longValueExact();
        } catch (ArithmeticException | NumberFormatException malformedAmount) {
            return null;
        }
    }

    private String toYuan(long amount) {
        return BigDecimal.valueOf(amount, 2).toPlainString();
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private AppException error(ResponseCode code) {
        return new AppException(code.getCode(), code.getInfo(), code.getCategory());
    }
}
