package com.github.chenzm77.payment.infrastructure.config;

import com.alipay.api.AlipayClient;
import com.alipay.api.DefaultAlipayClient;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class PaymentConfig {

    @Bean
    public AlipayClient alipayClient(AlipaySandboxProperties properties) {
        var client = new DefaultAlipayClient(
                properties.getGatewayUrl(),
                properties.getAppId(),
                properties.getAppPrivateKey(),
                properties.getFormat(),
                properties.getCharset(),
                properties.getAlipayPublicKey(),
                properties.getSignType()
        );
        client.setConnectTimeout(1000);
        client.setReadTimeout(1500);
        return client;
    }
}
