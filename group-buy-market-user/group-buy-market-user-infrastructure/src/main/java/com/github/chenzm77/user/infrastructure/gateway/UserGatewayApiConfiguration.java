package com.github.chenzm77.user.infrastructure.gateway;

import com.github.chenzm77.gateway.GatewayApiConfiguration;
import org.apache.dubbo.rpc.service.GenericException;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

/** 本服务显式接入公共扫描和发布设施，不扩大 Spring 扫描范围。 */
@Configuration(proxyBeanMethods = false)
@Import(GatewayApiConfiguration.class)
public class UserGatewayApiConfiguration {

}
