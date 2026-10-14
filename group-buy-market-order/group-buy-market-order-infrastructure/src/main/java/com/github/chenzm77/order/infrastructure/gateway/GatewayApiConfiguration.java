package com.github.chenzm77.order.infrastructure.gateway;

import com.alibaba.nacos.api.NacosFactory;
import com.alibaba.nacos.api.PropertyKeyConst;
import com.alibaba.nacos.api.config.ConfigService;
import com.alibaba.nacos.api.exception.NacosException;
import lombok.Data;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.util.StringUtils;

import java.util.Properties;

/** 只负责基础设施装配，不参与下单业务。关闭客户端不会删除 Nacos 中的目录。 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "gateway-api", name = "enabled", havingValue = "true", matchIfMissing = true)
@EnableConfigurationProperties(GatewayApiConfiguration.NacosPublicationProperties.class)
public class GatewayApiConfiguration {

    @Bean(destroyMethod = "shutDown")
    @Lazy // 首次发布时才创建客户端，创建失败由注册入口收口，不阻止容器初始化。
    public ConfigService gatewayApiConfigService(NacosPublicationProperties settings) throws NacosException {
        if (!StringUtils.hasText(settings.getServerAddr()) || !StringUtils.hasText(settings.getNamespace())) {
            throw new IllegalArgumentException("网关目录的 Nacos 地址与 Namespace 不能为空");
        }
        if (StringUtils.hasText(settings.getUsername()) != StringUtils.hasText(settings.getPassword())) {
            throw new IllegalArgumentException("Nacos 用户名和密码必须同时提供");
        }
        Properties connection = new Properties();
        connection.setProperty(PropertyKeyConst.SERVER_ADDR, settings.getServerAddr());
        connection.setProperty(PropertyKeyConst.NAMESPACE, settings.getNamespace());
        if (StringUtils.hasText(settings.getUsername())) {
            connection.setProperty(PropertyKeyConst.USERNAME, settings.getUsername());
            connection.setProperty(PropertyKeyConst.PASSWORD, settings.getPassword());
        }
        return NacosFactory.createConfigService(connection);
    }

    @Bean
    public GatewayApiScanner gatewayApiScanner() {
        return new GatewayApiScanner();
    }

    @Bean
    @Lazy
    public NacosGatewayApiPublisher nacosGatewayApiPublisher(
            @Qualifier("gatewayApiConfigService") ConfigService client, NacosPublicationProperties settings) {
        return new NacosGatewayApiPublisher(client, settings.getGroup(), settings.getTimeoutMs(),
                settings.getMaxAttempts(), settings.getRetryIntervalMs());
    }

    @Data
    @ConfigurationProperties(prefix = "gateway-api.nacos")
    public static class NacosPublicationProperties {
        private String serverAddr = "127.0.0.1:8848";
        private String namespace = "group-buy-market-dev";
        private String group = "GROUP_BUY_MARKET";
        private String username = "";
        private String password = "";
        private long timeoutMs = 3000;
        private int maxAttempts = 3;
        private long retryIntervalMs = 200;
    }
}
