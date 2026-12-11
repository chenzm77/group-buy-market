package com.github.chenzm77.payment.infrastructure.adapter.channel;

import com.alipay.api.AlipayClient;
import com.alipay.api.internal.util.AlipaySignature;
import com.alipay.api.request.AlipayTradeFastpayRefundQueryRequest;
import com.alipay.api.response.AlipayTradeFastpayRefundQueryResponse;
import com.github.chenzm77.common.exception.AppException;
import com.github.chenzm77.payment.app.acl.PayChannelProvider.RefundStatus;
import com.github.chenzm77.payment.app.acl.PayChannelProvider.TradeStatus;
import com.github.chenzm77.payment.infrastructure.config.AlipaySandboxProperties;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.time.Instant;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class AlipaySandboxProviderTest {

    @Test
    void verifiedNotificationUsesCentsAndChannelPaymentTime() throws Exception {
        var keys = KeyPairGenerator.getInstance("RSA");
        keys.initialize(2048);
        KeyPair pair = keys.generateKeyPair();
        var properties = new AlipaySandboxProperties();
        properties.setAlipayPublicKey(Base64.getEncoder().encodeToString(pair.getPublic().getEncoded()));
        properties.setAppId("app");
        properties.setSellerId("seller");
        var adapter = new AlipaySandboxProviderImpl(mock(AlipayClient.class), properties);
        var params = new HashMap<>(Map.of("app_id", "app", "seller_id", "seller", "total_amount", "99.0",
                "out_trade_no", "P1", "trade_no", "A1", "trade_status", "TRADE_SUCCESS",
                "gmt_payment", "2026-12-11 12:02:58"));
        var signature = AlipaySignature.rsaSign(AlipaySignature.getSignContent(params),
                Base64.getEncoder().encodeToString(pair.getPrivate().getEncoded()), "UTF-8", "RSA2");
        params.put("sign_type", "RSA2");
        params.put("sign", signature);

        var result = adapter.verifyNotify(new HashMap<>(params));
        assertEquals(TradeStatus.PAID, result.status());
        assertEquals(9900L, result.amount());
        assertEquals(Instant.parse("2026-12-11T04:02:58Z").toEpochMilli(), result.paidAt());
        params.put("total_amount", "1.00");
        assertThrows(AppException.class, () -> adapter.verifyNotify(params));
    }

    @Test
    void successfulRefundQueryCallStillRequiresMatchingChannelRefundStatus() throws Exception {
        var client = mock(AlipayClient.class);
        var adapter = new AlipaySandboxProviderImpl(client, new AlipaySandboxProperties());
        var response = new AlipayTradeFastpayRefundQueryResponse();
        response.setCode("10000");
        response.setOutTradeNo("P1");
        response.setOutRequestNo("R1");
        response.setRefundAmount("99.00");
        when(client.execute(any(AlipayTradeFastpayRefundQueryRequest.class))).thenReturn(response);

        assertEquals(RefundStatus.UNKNOWN, adapter.queryRefund("P1", "R1").status());
        response.setRefundStatus("REFUND_SUCCESS");
        assertEquals(RefundStatus.SUCCEEDED, adapter.queryRefund("P1", "R1").status());
        assertEquals(9900L, adapter.queryRefund("P1", "R1").amount());
        assertEquals(RefundStatus.UNKNOWN, adapter.queryRefund("P1", "R2").status());
    }
}
