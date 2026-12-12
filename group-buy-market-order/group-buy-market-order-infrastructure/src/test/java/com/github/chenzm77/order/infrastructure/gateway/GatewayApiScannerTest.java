package com.github.chenzm77.order.infrastructure.gateway;

import com.github.chenzm77.common.gateway.*;
import com.github.chenzm77.gateway.GatewayApiScanner;
import com.github.chenzm77.order.api.IOrderService;
import org.apache.dubbo.common.URL;
import org.apache.dubbo.config.ServiceConfig;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class GatewayApiScannerTest {
    private final GatewayApiScanner scanner = new GatewayApiScanner();

    @Test
    void scansOnlyAnnotatedInterfaceMethodsAndUsesResolvedExportCoordinates() {
        ServiceConfig<?> service = exported(IOrderService.class);
        when(service.getGroup()).thenReturn("wrong-unresolved-bean-group");
        when(service.getVersion()).thenReturn("wrong-unresolved-bean-version");
        GatewayApiManifest manifest = scanner.scan(List.of(service), "group-buy-market-order", "1.0.0");
        assertEquals(List.of("listFailedSystemRefunds", "retrySystemRefund", "cancelOrder", "createOrder", "queryOrder", "listOrders"),
                manifest.getRoutes().stream().map(route -> route.getBackend().dubbo().methodName()).toList());
        assertTrue(manifest.getRoutes().stream().allMatch(route ->
                route.getBackend().dubbo().dubboGroup().equals("resolved-group")
                        && route.getBackend().dubbo().dubboVersion().equals("1.0.0")));
        var createOrder = manifest.getRoutes().stream()
                .filter(route -> route.getBackend().dubbo().methodName().equals("createOrder"))
                .findFirst().orElseThrow();
        assertEquals("com.github.chenzm77.order.api.dto.CreateOrderCommandDTO",
                createOrder.getBackend().dubbo().parameterTypes().getFirst());
        verify(service, never()).getRef(); // 不读取目标实例或代理类，所以不会漏掉接口注解。
    }

    @Test
    void supportsPublicAndAdminAndParameterlessMethods() {
        GatewayApiManifest manifest = scanner.scan(List.of(exported(PermissionApi.class)), "sample", "1.0.0");
        assertEquals(List.of(GatewayAccess.ADMIN, GatewayAccess.PUBLIC),
                manifest.getRoutes().stream().map(GatewayRoute::getAccess).toList());
        assertTrue(manifest.getRoutes().stream().allMatch(route -> route.getBackend().dubbo().parameterTypes().isEmpty()));
    }

    @Test
    void rejectsDuplicatePathsInTheSameService() {
        assertThrows(IllegalArgumentException.class,
                () -> scanner.scan(List.of(exported(DuplicateApi.class)), "sample", "1.0.0"));
    }

    @Test
    void annotatedInterfaceMustBeExportedOverDubbo() {
        ServiceConfig<?> service = exported(IOrderService.class);
        when(service.isExported()).thenReturn(false);
        assertThrows(IllegalStateException.class, () -> scanner.scan(List.of(service), "order", "1.0.0"));
        when(service.isExported()).thenReturn(true);
        when(service.getExportedUrls()).thenReturn(List.of(URL.valueOf("injvm://127.0.0.1/sample")));
        assertThrows(IllegalStateException.class, () -> scanner.scan(List.of(service), "order", "1.0.0"));
    }

    @Test
    void rejectsInconsistentExportVersions() {
        ServiceConfig<?> service = exported(IOrderService.class);
        when(service.getExportedUrls()).thenReturn(List.of(
                URL.valueOf("dubbo://127.0.0.1:20880/sample?version=1"),
                URL.valueOf("dubbo://127.0.0.1:20881/sample?version=2")));
        assertThrows(IllegalStateException.class, () -> scanner.scan(List.of(service), "order", "1.0.0"));
    }

    @Test
    void rejectsUnsupportedPrimitiveSignatureAndMissingServiceBeans() {
        assertThrows(IllegalArgumentException.class,
                () -> scanner.scan(List.of(exported(UnsupportedApi.class)), "sample", "1.0.0"));
        assertThrows(IllegalStateException.class, () -> scanner.scan(List.of(), "sample", "1.0.0"));
    }

    @Test
    void internalOnlyServicePublishesAnEmptyVersionedContract() {
        GatewayApiManifest manifest = scanner.scan(List.of(exported(InternalApi.class)), "sample", "1.0.0");
        assertTrue(manifest.getRoutes().isEmpty());
    }

    @Test
    void dtoDoesNotNeedToImplementJavaSerializableForMetadataScanning() {
        GatewayApiManifest manifest = scanner.scan(List.of(exported(PlainDtoApi.class)), "sample", "1.0.0");
        assertEquals(List.of(PlainDto.class.getName()), manifest.getRoutes().getFirst().getBackend().dubbo().parameterTypes());
    }

    @Test
    void publishesReleaseIdentityAndActualDubboInterfaceVersionIndependently() {
        var internal = scanner.scan(List.of(exported(InternalApi.class)), "sample", "2.0.0");
        assertEquals("2.0.0", internal.getServiceVersion());
        assertTrue(internal.getRoutes().isEmpty());

        var external = scanner.scan(List.of(exported(IOrderService.class)), "sample", "2.0.0");
        assertEquals("2.0.0", external.getServiceVersion());
        assertFalse(external.getRoutes().isEmpty());
        external.getRoutes().forEach(route -> assertEquals("1.0.0", route.getBackend().dubbo().dubboVersion()));
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private ServiceConfig<?> exported(Class<?> type) {
        ServiceConfig<?> service = mock(ServiceConfig.class);
        doReturn(type).when(service).getInterfaceClass();
        when(service.isExported()).thenReturn(true);
        when(service.getExportedUrls()).thenReturn(List.of(URL.valueOf(
                "dubbo://127.0.0.1:20880/" + type.getName() + "?group=resolved-group&version=1.0.0")));
        return service;
    }

    interface PermissionApi {
        @GatewayApi(path = "/api/public", method = GatewayHttpMethod.GET, access = GatewayAccess.PUBLIC)
        String read();
        @GatewayApi(path = "/api/admin", method = GatewayHttpMethod.POST, access = GatewayAccess.ADMIN)
        void write();
    }

    interface DuplicateApi {
        @GatewayApi(path = "/api/duplicate", method = GatewayHttpMethod.GET, access = GatewayAccess.PUBLIC)
        String read();
        @GatewayApi(path = "/api/duplicate", method = GatewayHttpMethod.GET, access = GatewayAccess.ADMIN)
        String readAgain();
    }

    interface UnsupportedApi {
        @GatewayApi(path = "/api/bad", method = GatewayHttpMethod.POST, access = GatewayAccess.ADMIN)
        void write(Long id);
    }

    interface InternalApi { void internal(); }

    static class PlainDto { }

    interface PlainDtoApi {
        @GatewayApi(path = "/api/plain-dto", method = GatewayHttpMethod.POST, access = GatewayAccess.LOGIN)
        void write(PlainDto request);
    }
}
