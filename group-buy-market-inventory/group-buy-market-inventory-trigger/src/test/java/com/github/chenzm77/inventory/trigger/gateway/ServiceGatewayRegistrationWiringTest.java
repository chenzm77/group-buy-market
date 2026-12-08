package com.github.chenzm77.inventory.trigger.gateway;

import com.alibaba.nacos.api.config.ConfigService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.chenzm77.common.gateway.GatewayApiManifest;
import com.github.chenzm77.gateway.NacosGatewayApiPublisher;
import com.github.chenzm77.inventory.api.IInventoryService;
import com.github.chenzm77.inventory.trigger.Application;
import org.apache.dubbo.common.URL;
import org.apache.dubbo.config.spring.ServiceBean;
import org.apache.dubbo.config.spring.context.annotation.EnableDubbo;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Import;
import java.time.Duration;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ServiceGatewayRegistrationWiringTest {
    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void startupImportsPublishOnceWithItsOwnIdentity() throws Exception {
        ConfigService client = mock(ConfigService.class);
        java.util.Map<String, String> remote = new java.util.HashMap<>();
        when(client.getConfig(anyString(), eq("GROUP_BUY_MARKET"), eq(3000L)))
                .thenAnswer(call -> remote.get(call.getArgument(0)));
        when(client.publishConfigCas(anyString(), anyString(), anyString(), anyString(), eq("json")))
                .thenAnswer(call -> { remote.put(call.getArgument(0), call.getArgument(2)); return true; });
        ServiceBean service = mock(ServiceBean.class);
        when(service.getInterfaceClass()).thenReturn(IInventoryService.class);
        when(service.isExported()).thenReturn(true);
        when(service.getExportedUrls()).thenReturn(List.of(URL.valueOf(
                "dubbo://127.0.0.1:20880/" + IInventoryService.class.getName() + "?version=" + Application.SERVICE_VERSION)));
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.getBeanFactory().registerSingleton("serviceBean", service);
            registerGatewayBeans(context);
            context.refresh();
            // 配置定义注册完再放入网络端点 mock，避免同名 Bean 定义重置预注册单例。
            context.getBeanFactory().registerSingleton("gatewayApiConfigService", client);
            ApplicationReadyEvent event = new ApplicationReadyEvent(new SpringApplication(), new String[0], context, Duration.ZERO);
            assertDoesNotThrow(() -> context.publishEvent(event));
            context.publishEvent(event);
            ArgumentCaptor<String> content = ArgumentCaptor.forClass(String.class);
            verify(client, times(1)).publishConfigCas(eq("group-buy-market-inventory-gateway-api-" + Application.SERVICE_VERSION + ".json"),
                    eq("GROUP_BUY_MARKET"), content.capture(), anyString(), eq("json"));
            GatewayApiManifest manifest = new ObjectMapper().readValue(content.getValue(), GatewayApiManifest.class);
            assertEquals(InventoryGatewayApiRegistration.SERVICE_NAME, manifest.getServiceName());
            assertEquals(Application.SERVICE_VERSION, manifest.getServiceVersion());
            assertEquals(1, manifest.getRoutes().size());
            var stockRoute = manifest.getRoutes().getFirst();
            assertEquals("/api/admin/inventory/stock", stockRoute.getPath());
            assertEquals(com.github.chenzm77.common.gateway.GatewayAccess.ADMIN, stockRoute.getAccess());
            ArgumentCaptor<String> catalog = ArgumentCaptor.forClass(String.class);
            verify(client, times(1)).publishConfigCas(eq("group-buy-market-gateway-catalog.json"),
                    eq("GROUP_BUY_MARKET"), catalog.capture(), anyString(), eq("json"));
            var registered = new ObjectMapper().readTree(catalog.getValue());
            assertEquals(2, registered.get("schemaVersion").asInt());
            assertEquals(manifest.dataId(), registered.get("dataIds").get(0).asText());
        }
        verify(client, never()).removeConfig(anyString(), anyString());
    }

    @Test
    void disablingRegistrationRemovesPublisherAndListener() {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            TestPropertyValues.of("gateway-api.enabled=false").applyTo(context);
            registerGatewayBeans(context);
            context.refresh();
            assertTrue(context.getBeansOfType(NacosGatewayApiPublisher.class).isEmpty());
            assertTrue(context.getBeansOfType(InventoryGatewayApiRegistration.class).isEmpty());
        }
    }

    @Test
    void dubboScansTheActualProviderPackage() {
        EnableDubbo annotation = Application.class.getAnnotation(EnableDubbo.class);
        assertArrayEquals(new String[]{"com.github.chenzm77.inventory.trigger.rpc"}, annotation.scanBasePackages());
    }

    @Test
    void providerAndManifestUseTheSameReleaseIdentity() {
        var provider = com.github.chenzm77.inventory.trigger.rpc.InventoryServiceRpc.class.getAnnotation(
                org.apache.dubbo.config.annotation.DubboService.class);
        assertEquals(Application.SERVICE_VERSION, provider.version());
    }

    private void registerGatewayBeans(AnnotationConfigApplicationContext context) {
        Import imports = Application.class.getDeclaredAnnotation(Import.class);
        assertNotNull(imports, "启动类必须显式导入网关公共配置");
        context.register(imports.value());
        context.register(InventoryGatewayApiRegistration.class);
    }

}
