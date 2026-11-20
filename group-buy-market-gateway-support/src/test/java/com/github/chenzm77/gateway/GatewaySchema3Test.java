package com.github.chenzm77.gateway;

import com.github.chenzm77.common.gateway.*;
import org.apache.dubbo.common.URL;
import org.apache.dubbo.config.ServiceConfig;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.support.GenericApplicationContext;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class GatewaySchema3Test {
    private GatewayApiManifest fixture(String file) throws Exception {
        return NacosGatewayApiPublisher.decode(Files.readString(
                Path.of("../group-buy-market-gateway/testdata/contracts", file)));
    }

    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void realAuthAnnotationsMatchSharedGoContract() throws Exception {
        ServiceConfig<?> service = mock(ServiceConfig.class);
        doReturn(Class.forName("com.github.chenzm77.auth.api.v1_0_0.IAuthService")).when(service).getInterfaceClass();
        when(service.isExported()).thenReturn(true);
        when(service.getExportedUrls()).thenReturn(List.of(URL.valueOf("dubbo://127.0.0.1:20880/"
                + "com.github.chenzm77.auth.api.v1_0_0.IAuthService?group=resolved-group&version=1.0.0")));
        GatewayApiManifest manifest = new GatewayApiScanner().scan(List.of(service), "group-buy-market-auth", "1.0.0");
        assertEquals(fixture("schema3-auth.json"), manifest);
        assertEquals(manifest, NacosGatewayApiPublisher.decode(NacosGatewayApiPublisher.encode(manifest)));
    }

    @Test
    void httpContractRoundTripsAndPublishesAtStartupWithoutDubboService() throws Exception {
        GatewayApiManifest manifest = fixture("schema3-http.json");
        assertEquals(manifest, NacosGatewayApiPublisher.decode(NacosGatewayApiPublisher.encode(manifest)));
        try (GenericApplicationContext context = new GenericApplicationContext()) {
            context.registerBean(GatewayRouteContributor.class, () -> version -> {
                assertEquals("2.0.0", version);
                return manifest.getRoutes();
            });
            context.refresh();
            NacosGatewayApiPublisher publisher = mock(NacosGatewayApiPublisher.class);
            GatewayApiRegistration registration = new GatewayApiRegistration(context, new GatewayApiScanner(),
                    publisher, "demo-http", "2.0.0");
            ApplicationReadyEvent event = new ApplicationReadyEvent(new SpringApplication(), new String[0], context, Duration.ZERO);
            registration.onApplicationEvent(event);
            registration.onApplicationEvent(event);
            verify(publisher, times(1)).publish(manifest);
        }
    }

    @Test
    void httpRoutesRejectInstanceCoordinates() throws Exception {
        String raw = Files.readString(Path.of("../group-buy-market-gateway/testdata/contracts/schema3-http.json"));
        for (String extra : List.of("\"endpoints\": [\"http://localhost:8081\"]", "\"nacos\": {\"serviceName\": \"other\"}")) {
            String changed = raw.replace("\"http\": {", "\"http\": {" + extra + ",");
            assertThrows(IllegalArgumentException.class, () -> NacosGatewayApiPublisher.decode(changed));
        }
    }

    @Test
    void nestedComponentConfigurationCannotBeChangedAfterPublication() {
        Map<String, Object> headers = new HashMap<>(Map.of("X-Test", "before"));
        GatewayBehavior.Component component = new GatewayBehavior.Component("set-response-headers.v1", Map.of("set", headers));
        headers.put("X-Test", "after");
        assertEquals("before", ((Map<?, ?>) component.config().get("set")).get("X-Test"));
    }

    @Test
    void strictNestedContractRejectsMissingOrUnknownFields() throws Exception {
        String raw = NacosGatewayApiPublisher.encode(fixture("schema3-auth.json"));
        for (String changed : List.of(raw.replace("\"requestAdapter\"", "\"access\" : [], \"requestAdapter\""),
                raw.replace("\"requestAdapter\"", "\"RequestAdapter\""),
                raw.replace("\"parameterTypes\" : [ ]", "\"parameterTypes\" : null"))) {
            assertNotEquals(raw, changed);
            assertThrows(IllegalArgumentException.class, () -> NacosGatewayApiPublisher.decode(changed));
        }
    }
}
