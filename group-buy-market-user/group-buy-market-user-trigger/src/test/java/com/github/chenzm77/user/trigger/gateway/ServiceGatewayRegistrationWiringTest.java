package com.github.chenzm77.user.trigger.gateway;

import com.alibaba.nacos.api.config.ConfigService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.chenzm77.common.gateway.GatewayAccess;
import com.github.chenzm77.common.gateway.GatewayApiManifest;
import com.github.chenzm77.gateway.NacosGatewayApiPublisher;
import com.github.chenzm77.user.api.IUserService;
import com.github.chenzm77.user.trigger.Application;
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
        when(service.getInterfaceClass()).thenReturn(IUserService.class);
        when(service.isExported()).thenReturn(true);
        when(service.getExportedUrls()).thenReturn(List.of(URL.valueOf(
                "dubbo://127.0.0.1:20880/" + IUserService.class.getName() + "?version=" + Application.SERVICE_VERSION)));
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
            verify(client, times(1)).publishConfigCas(eq("group-buy-market-user-gateway-api-" + Application.SERVICE_VERSION + ".json"),
                    eq("GROUP_BUY_MARKET"), content.capture(), anyString(), eq("json"));
            GatewayApiManifest manifest = new ObjectMapper().readValue(content.getValue(), GatewayApiManifest.class);
            assertEquals(UserGatewayApiRegistration.SERVICE_NAME, manifest.getServiceName());
            assertEquals(Application.SERVICE_VERSION, manifest.getServiceVersion());
            assertEquals(8, manifest.getRoutes().size());
            assertTrue(manifest.getRoutes().stream().anyMatch(route ->
                    "/api/admin/users/ban".equals(route.getPath())
                            && route.getAccess() == GatewayAccess.ADMIN));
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
            assertTrue(context.getBeansOfType(UserGatewayApiRegistration.class).isEmpty());
        }
    }

    @Test
    void dubboScansTheActualProviderPackage() {
        EnableDubbo annotation = Application.class.getAnnotation(EnableDubbo.class);
        assertArrayEquals(new String[]{"com.github.chenzm77.user.trigger.rpc"}, annotation.scanBasePackages());
    }

    @Test
    void providerAndManifestUseTheSameReleaseIdentity() {
        var provider = com.github.chenzm77.user.trigger.rpc.UserServiceRpc.class.getAnnotation(
                org.apache.dubbo.config.annotation.DubboService.class);
        assertEquals(Application.SERVICE_VERSION, provider.version());
    }

    private void registerGatewayBeans(AnnotationConfigApplicationContext context) {
        Import imports = Application.class.getDeclaredAnnotation(Import.class);
        assertNotNull(imports, "启动类必须显式导入网关公共配置");
        context.register(imports.value());
        context.register(UserGatewayApiRegistration.class);
    }

}
