package com.github.chenzm77.order.trigger.gateway;

import com.alibaba.nacos.api.config.ConfigService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.chenzm77.common.gateway.GatewayApiManifest;
import com.github.chenzm77.common.gateway.GatewayAccess;
import com.github.chenzm77.order.api.IOrderService;
import com.github.chenzm77.gateway.GatewayApiConfiguration;
import com.github.chenzm77.gateway.GatewayApiScanner;
import com.github.chenzm77.gateway.NacosGatewayApiPublisher;
import org.apache.dubbo.common.URL;
import org.apache.dubbo.config.spring.ServiceBean;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.support.GenericApplicationContext;

import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** 真实 Spring 事件 + 扫描器 + 发布器，只有 Nacos 网络端点替换为 mock。 */
@ExtendWith(OutputCaptureExtension.class)
class OrderGatewayApiRegistrationTest {
    @Test
    void orderBootExplicitlyScansThePackageContainingRpcProviders() {
        var annotation = com.github.chenzm77.order.trigger.Application.class.getAnnotation(
                org.apache.dubbo.config.spring.context.annotation.EnableDubbo.class);
        assertArrayEquals(new String[]{"com.github.chenzm77.order.trigger.rpc"}, annotation.scanBasePackages());
    }

    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void readyEventPublishesUserAndAdminRoutesOnceAndOmitsInternalDecisionQuery() throws Exception {
        ConfigService nacos = mock(ConfigService.class);
        java.util.Map<String, String> remote = new java.util.HashMap<>();
        when(nacos.getConfig(anyString(), eq("GROUP_BUY_MARKET"), eq(3000L)))
                .thenAnswer(call -> remote.get(call.getArgument(0)));
        when(nacos.publishConfigCas(anyString(), anyString(), anyString(), anyString(), eq("json")))
                .thenAnswer(call -> { remote.put(call.getArgument(0), call.getArgument(2)); return true; });
        ServiceBean service = mock(ServiceBean.class);
        when(service.getInterfaceClass()).thenReturn(IOrderService.class);
        when(service.isExported()).thenReturn(true);
        when(service.getExportedUrls()).thenReturn(List.of(URL.valueOf(
                "dubbo://127.0.0.1:20896/" + IOrderService.class.getName() + "?version=1.0.0")));
        try (GenericApplicationContext context = new GenericApplicationContext()) {
            context.registerBean("orderServiceBean", ServiceBean.class, () -> service);
            OrderGatewayApiRegistration registration = new OrderGatewayApiRegistration(context,
                    new GatewayApiScanner(), new NacosGatewayApiPublisher(nacos, "GROUP_BUY_MARKET", 3000, 3, 0));
            context.addApplicationListener(registration);
            context.refresh();
            ApplicationReadyEvent event = new ApplicationReadyEvent(new SpringApplication(),
                    new String[0], context, Duration.ZERO);
            context.publishEvent(event);
            context.publishEvent(event);
            ArgumentCaptor<String> json = ArgumentCaptor.forClass(String.class);
            verify(nacos, times(1)).publishConfigCas(eq("group-buy-market-order-gateway-api-1.0.0.json"),
                    eq("GROUP_BUY_MARKET"), json.capture(), anyString(), eq("json"));
            GatewayApiManifest manifest = new ObjectMapper().readValue(json.getValue(), GatewayApiManifest.class);
            assertEquals("1.0.0", manifest.getServiceVersion());
            assertEquals(List.of("listFailedSystemRefunds", "retrySystemRefund", "cancelOrder", "createOrder", "queryOrder", "listOrders"),
                    manifest.getRoutes().stream().map(route -> route.getBackend().dubbo().methodName()).toList());
            assertEquals(List.of(GatewayAccess.ADMIN, GatewayAccess.ADMIN, GatewayAccess.LOGIN, GatewayAccess.LOGIN, GatewayAccess.LOGIN, GatewayAccess.LOGIN),
                    manifest.getRoutes().stream().map(route -> route.getAccess()).toList());
            assertFalse(json.getValue().contains("queryOrderCreationDecision"));
        }
        verify(nacos, never()).removeConfig(anyString(), anyString());
    }

    @Test
    void childContextReadyEventDoesNotTriggerParentPublication() {
        try (GenericApplicationContext parent = new GenericApplicationContext();
             GenericApplicationContext child = new GenericApplicationContext(parent)) {
            GatewayApiScanner scanner = mock(GatewayApiScanner.class);
            NacosGatewayApiPublisher publisher = mock(NacosGatewayApiPublisher.class);
            parent.addApplicationListener(new OrderGatewayApiRegistration(parent, scanner, publisher));
            parent.refresh();
            child.refresh();
            child.publishEvent(new ApplicationReadyEvent(new SpringApplication(), new String[0], child, Duration.ZERO));
            verifyNoInteractions(scanner, publisher);
        }
    }

    @Test
    void scanFailureIsLoggedWithoutStoppingTheApplicationOrPublishingPartialResults(CapturedOutput output) {
        try (GenericApplicationContext context = new GenericApplicationContext()) {
            NacosGatewayApiPublisher publisher = mock(NacosGatewayApiPublisher.class);
            context.addApplicationListener(new OrderGatewayApiRegistration(context, new GatewayApiScanner(), publisher));
            context.refresh();
            assertDoesNotThrow(() -> context.publishEvent(
                    new ApplicationReadyEvent(new SpringApplication(), new String[0], context, Duration.ZERO)));
            assertTrue(context.isActive());
            verifyNoInteractions(publisher);
            assertTrue(output.getAll().contains("gateway API catalog registration failed"));
            assertFalse(output.getAll().contains("gateway API catalog ready:"));
        }
    }

    @Test
    void publicationFailureIsLoggedAndReadyEventDoesNotRetryIndefinitely(CapturedOutput output) {
        try (GenericApplicationContext context = new GenericApplicationContext()) {
            GatewayApiScanner scanner = mock(GatewayApiScanner.class);
            GatewayApiManifest manifest = new GatewayApiManifest(3, "group-buy-market-order", "1.0.0", List.of());
            when(scanner.scan(anyList(), anyString(), anyString())).thenReturn(manifest);
            NacosGatewayApiPublisher publisher = mock(NacosGatewayApiPublisher.class);
            when(publisher.publish(manifest)).thenThrow(new IllegalStateException("发布重试已耗尽"));
            context.addApplicationListener(new OrderGatewayApiRegistration(context, scanner, publisher));
            context.refresh();
            ApplicationReadyEvent event = new ApplicationReadyEvent(new SpringApplication(),
                    new String[0], context, Duration.ZERO);
            assertDoesNotThrow(() -> context.publishEvent(event));
            assertDoesNotThrow(() -> context.publishEvent(event));
            assertTrue(context.isActive());
            verify(publisher, times(1)).publish(manifest);
            assertTrue(output.getAll().contains("gateway API catalog registration failed"));
            assertFalse(output.getAll().contains("gateway API catalog ready:"));
        }
    }

    @Test
    void alreadyPublishedContractCanCompleteCatalogRegistration(CapturedOutput output) {
        try (GenericApplicationContext context = new GenericApplicationContext()) {
            GatewayApiScanner scanner = mock(GatewayApiScanner.class);
            GatewayApiManifest manifest = new GatewayApiManifest(3, "group-buy-market-order", "1.0.0", List.of());
            when(scanner.scan(anyList(), anyString(), anyString())).thenReturn(manifest);
            NacosGatewayApiPublisher publisher = mock(NacosGatewayApiPublisher.class);
            when(publisher.publish(manifest)).thenReturn(
                    NacosGatewayApiPublisher.PublicationResult.ALREADY_CURRENT);
            context.addApplicationListener(new OrderGatewayApiRegistration(context, scanner, publisher));
            context.refresh();
            assertDoesNotThrow(() -> context.publishEvent(new ApplicationReadyEvent(new SpringApplication(),
                    new String[0], context, Duration.ZERO)));
            assertTrue(context.isActive());
            assertTrue(output.getAll().contains("gateway API catalog ready:"));
        }
    }

    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void lazyClientCreationFailureIsCaughtByRegistrationInsteadOfFailingContextStartup(CapturedOutput output) {
        ServiceBean service = mock(ServiceBean.class);
        when(service.getInterfaceClass()).thenReturn(IOrderService.class);
        when(service.isExported()).thenReturn(true);
        when(service.getExportedUrls()).thenReturn(List.of(URL.valueOf(
                "dubbo://127.0.0.1:20896/" + IOrderService.class.getName() + "?version=1.0.0")));
        new ApplicationContextRunner().withUserConfiguration(GatewayApiConfiguration.class,
                        OrderGatewayApiRegistration.class)
                .withPropertyValues("gateway-api.nacos.server-addr=")
                .withBean("orderServiceBean", ServiceBean.class, () -> service)
                .run(context -> {
                    assertNull(context.getStartupFailure());
                    // 即使注册入口已创建，也尚未创建专用 Nacos 客户端。
                    assertFalse(context.getBeanFactory().containsSingleton("gatewayApiConfigService"));
                    assertFalse(context.getBeanFactory().containsSingleton("nacosGatewayApiPublisher"));
                    assertDoesNotThrow(() -> context.publishEvent(new ApplicationReadyEvent(new SpringApplication(),
                            new String[0], context.getSourceApplicationContext(), Duration.ZERO)));
                    assertTrue(context.isActive());
                    assertTrue(output.getAll().contains("gateway API catalog registration failed"));
                    assertFalse(output.getAll().contains("gateway API catalog ready:"));
                });
    }

    @Test
    void explicitDisableDoesNotCreateNacosPublisherOrStartupListener() {
        new ApplicationContextRunner().withUserConfiguration(GatewayApiConfiguration.class,
                        OrderGatewayApiRegistration.class)
                .withPropertyValues("gateway-api.enabled=false")
                .run(context -> {
                    assertNull(context.getStartupFailure());
                    assertFalse(context.containsBean("gatewayApiConfigService"));
                    assertTrue(context.getBeansOfType(NacosGatewayApiPublisher.class).isEmpty());
                    assertTrue(context.getBeansOfType(OrderGatewayApiRegistration.class).isEmpty());
                });
    }
}
