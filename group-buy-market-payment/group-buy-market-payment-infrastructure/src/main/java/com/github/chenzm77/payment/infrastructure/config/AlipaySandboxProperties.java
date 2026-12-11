package com.github.chenzm77.payment.infrastructure.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Data
@Component
@ConfigurationProperties(prefix = "alipay.sandbox")
public class AlipaySandboxProperties {
    private String appId;
    private String appPrivateKey;
    private String alipayPublicKey;
    private String gatewayUrl;
    private String charset = "UTF-8";
    private String signType = "RSA2";
    private String format = "json";
    private String notifyUrl;
    private String returnUrl;
    private String sellerId;
}
