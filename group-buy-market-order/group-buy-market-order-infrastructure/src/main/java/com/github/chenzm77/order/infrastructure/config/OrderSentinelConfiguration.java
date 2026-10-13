package com.github.chenzm77.order.infrastructure.config;

import com.alibaba.csp.sentinel.datasource.nacos.NacosDataSource;
import com.alibaba.csp.sentinel.slots.block.flow.FlowRule;
import com.alibaba.csp.sentinel.slots.block.flow.FlowRuleManager;
import com.alibaba.csp.sentinel.slots.block.flow.FlowRuleUtil;
import com.alibaba.nacos.api.PropertyKeyConst;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.Data;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicBoolean;

/** 只加载本服务的限流规则；规则由官方数据源监听更新，在本进程执行。 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "sentinel", name = "enabled", havingValue = "true", matchIfMissing = true)
@EnableConfigurationProperties(OrderSentinelConfiguration.NacosRuleProperties.class)
public class OrderSentinelConfiguration {

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

    @Bean(destroyMethod = "close")
    public NacosDataSource<List<FlowRule>> sentinelFlowDataSource(NacosRuleProperties settings) {
        Properties connection = new Properties();
        connection.setProperty(PropertyKeyConst.SERVER_ADDR, settings.getServerAddr());
        connection.setProperty(PropertyKeyConst.NAMESPACE, settings.getNamespace());
        if (StringUtils.hasText(settings.getUsername()) != StringUtils.hasText(settings.getPassword())) {
            throw new IllegalArgumentException("Nacos 用户名和密码必须同时提供");
        }
        if (StringUtils.hasText(settings.getUsername())) {
            connection.setProperty(PropertyKeyConst.USERNAME, settings.getUsername());
            connection.setProperty(PropertyKeyConst.PASSWORD, settings.getPassword());
        }
        AtomicBoolean loaded = new AtomicBoolean();
        NacosDataSource<List<FlowRule>> source = new NacosDataSource<>(
                connection, settings.getGroup(), settings.getFlowDataId(), json -> {
                    List<FlowRule> rules = parseRules(json);
                    loaded.set(true);
                    return rules;
                });
        // 官方数据源会记录并吞掉首次读取异常；这里禁止无规则静默启动。
        if (!loaded.get()) {
            source.close();
            throw new IllegalStateException("无法加载 Sentinel 规则，请先初始化 Nacos 配置："
                    + settings.getFlowDataId());
        }
        FlowRuleManager.register2Property(source.getProperty());
        return source;
    }

    static List<FlowRule> parseRules(String json) {
        if (!StringUtils.hasText(json)) {
            throw new IllegalArgumentException("Sentinel 规则缺失；显式停用规则请发布 []");
        }
        try {
            List<FlowRule> rules = MAPPER.readValue(json, new TypeReference<List<FlowRule>>() {});
            if (rules == null || rules.stream().anyMatch(rule -> rule == null
                    || !FlowRuleUtil.isValidRule(rule))) {
                throw new IllegalArgumentException("Sentinel 规则必须是数组，且 resource、阈值和窗口参数必须有效");
            }
            return rules;
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Sentinel 规则不是合法的 FlowRule JSON 数组", e);
        }
    }

    @Data
    @ConfigurationProperties(prefix = "sentinel.nacos")
    public static class NacosRuleProperties {
        private String serverAddr = "127.0.0.1:8848";
        private String namespace = "group-buy-market-dev";
        private String group = "GROUP_BUY_MARKET";
        private String username = "";
        private String password = "";
        private String flowDataId = "group-buy-market-order-sentinel-flow.json";
    }
}
