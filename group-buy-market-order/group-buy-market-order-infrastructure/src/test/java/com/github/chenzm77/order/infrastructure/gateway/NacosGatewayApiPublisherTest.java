package com.github.chenzm77.order.infrastructure.gateway;

import com.alibaba.nacos.api.config.ConfigService;
import com.alibaba.nacos.api.exception.NacosException;
import com.github.chenzm77.common.gateway.*;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class NacosGatewayApiPublisherTest {
    private static final String GROUP = "GROUP_BUY_MARKET";
    private static final String DATA_ID = "group-buy-market-order-gateway-api.json";
    private final ConfigService client = mock(ConfigService.class);
    private final NacosGatewayApiPublisher publisher = new NacosGatewayApiPublisher(client, GROUP, 3000, 3, 0);

    private GatewayApiManifest manifest(long revision) {
        return new GatewayApiManifest(1, "group-buy-market-order", revision, List.of(new GatewayRoute(
                "/api/orders/detail", GatewayHttpMethod.GET, GatewayAccess.LOGIN, "sample.OrderService",
                "", "1.0.0", "query", List.of("sample.QueryDTO"))));
    }

    private String bootstrap() {
        return NacosGatewayApiPublisher.encode(new GatewayApiManifest(1, "group-buy-market-order", 0, List.of()));
    }

    @Test
    void firstInstanceUsesCasAgainstTheExactBootstrapContent() throws Exception {
        String raw = "  " + bootstrap() + "\n";
        when(client.getConfig(DATA_ID, GROUP, 3000)).thenReturn(raw);
        when(client.publishConfigCas(eq(DATA_ID), eq(GROUP), anyString(),
                eq(NacosGatewayApiPublisher.md5(raw)), eq("json"))).thenReturn(true);
        assertEquals(NacosGatewayApiPublisher.PublicationResult.PUBLISHED, publisher.publish(manifest(1)));
        ArgumentCaptor<String> content = ArgumentCaptor.forClass(String.class);
        verify(client).publishConfigCas(eq(DATA_ID), eq(GROUP), content.capture(),
                eq(NacosGatewayApiPublisher.md5(raw)), eq("json"));
        assertEquals(manifest(1), NacosGatewayApiPublisher.decode(content.getValue()));
    }

    @Test
    void sameRevisionAndContentDoesNotWriteAgain() throws Exception {
        when(client.getConfig(DATA_ID, GROUP, 3000)).thenReturn(NacosGatewayApiPublisher.encode(manifest(1)));
        assertEquals(NacosGatewayApiPublisher.PublicationResult.ALREADY_CURRENT, publisher.publish(manifest(1)));
        verify(client, never()).publishConfigCas(anyString(), anyString(), anyString(), anyString(), anyString());
    }

    @Test
    void olderInstanceCannotOverwriteNewerRevision() throws Exception {
        when(client.getConfig(DATA_ID, GROUP, 3000)).thenReturn(NacosGatewayApiPublisher.encode(manifest(2)));
        assertEquals(NacosGatewayApiPublisher.PublicationResult.SKIPPED_NEWER_REVISION,
                publisher.publish(manifest(1)));
        verify(client, never()).publishConfigCas(anyString(), anyString(), anyString(), anyString(), anyString());
    }

    @Test
    void sameRevisionWithDifferentContractFailsRatherThanOverwriting() throws Exception {
        GatewayApiManifest changed = new GatewayApiManifest(1, "group-buy-market-order", 1, List.of());
        when(client.getConfig(DATA_ID, GROUP, 3000)).thenReturn(NacosGatewayApiPublisher.encode(changed));
        assertThrows(IllegalStateException.class, () -> publisher.publish(manifest(1)));
        verify(client, never()).publishConfigCas(anyString(), anyString(), anyString(), anyString(), anyString());
    }

    @Test
    void newRevisionPublishesFullReplacementIncludingRemovedRoutes() throws Exception {
        when(client.getConfig(DATA_ID, GROUP, 3000)).thenReturn(NacosGatewayApiPublisher.encode(manifest(1)));
        when(client.publishConfigCas(anyString(), anyString(), anyString(), anyString(), eq("json")))
                .thenReturn(true);
        GatewayApiManifest emptyNew = new GatewayApiManifest(1, "group-buy-market-order", 2, List.of());
        publisher.publish(emptyNew);
        ArgumentCaptor<String> content = ArgumentCaptor.forClass(String.class);
        verify(client).publishConfigCas(eq(DATA_ID), eq(GROUP), content.capture(), anyString(), eq("json"));
        assertTrue(NacosGatewayApiPublisher.decode(content.getValue()).getRoutes().isEmpty());
    }

    @Test
    void casConflictRereadsAndAcceptsIdenticalWinner() throws Exception {
        when(client.getConfig(DATA_ID, GROUP, 3000))
                .thenReturn(bootstrap(), NacosGatewayApiPublisher.encode(manifest(1)));
        when(client.publishConfigCas(anyString(), anyString(), anyString(), anyString(), eq("json")))
                .thenReturn(false);
        assertEquals(NacosGatewayApiPublisher.PublicationResult.ALREADY_CURRENT, publisher.publish(manifest(1)));
        verify(client, times(1)).publishConfigCas(anyString(), anyString(), anyString(), anyString(), eq("json"));
    }

    @Test
    void casConflictCannotOverwriteAnEvenNewerWinner() throws Exception {
        when(client.getConfig(DATA_ID, GROUP, 3000))
                .thenReturn(bootstrap(), NacosGatewayApiPublisher.encode(manifest(2)));
        when(client.publishConfigCas(anyString(), anyString(), anyString(), anyString(), eq("json")))
                .thenReturn(false);
        assertEquals(NacosGatewayApiPublisher.PublicationResult.SKIPPED_NEWER_REVISION,
                publisher.publish(manifest(1)));
        verify(client, times(1)).publishConfigCas(anyString(), anyString(), anyString(), anyString(), eq("json"));
    }

    @Test
    void lostPublishAckIsRecoveredByReadingBackTheSameManifest() throws Exception {
        when(client.getConfig(DATA_ID, GROUP, 3000))
                .thenReturn(bootstrap(), NacosGatewayApiPublisher.encode(manifest(1)));
        when(client.publishConfigCas(anyString(), anyString(), anyString(), anyString(), eq("json")))
                .thenThrow(new NacosException(500, "ACK lost"));
        assertEquals(NacosGatewayApiPublisher.PublicationResult.ALREADY_CURRENT, publisher.publish(manifest(1)));
    }

    @Test
    void readFailureHasBoundedRetries() throws Exception {
        when(client.getConfig(DATA_ID, GROUP, 3000)).thenThrow(new NacosException(500, "unavailable"));
        assertThrows(IllegalStateException.class, () -> publisher.publish(manifest(1)));
        verify(client, times(3)).getConfig(DATA_ID, GROUP, 3000);
    }

    @Test
    void repeatedCasConflictsHaveBoundedRetries() throws Exception {
        when(client.getConfig(DATA_ID, GROUP, 3000)).thenReturn(bootstrap());
        assertThrows(IllegalStateException.class, () -> publisher.publish(manifest(1)));
        verify(client, times(3)).publishConfigCas(anyString(), anyString(), anyString(), anyString(), eq("json"));
    }

    @Test
    void missingBootstrapDoesNotUseUnsafeUnconditionalCreate() throws Exception {
        assertThrows(IllegalStateException.class, () -> publisher.publish(manifest(1)));
        verify(client, never()).publishConfigCas(anyString(), anyString(), anyString(), anyString(), anyString());
        verify(client, never()).publishConfig(anyString(), anyString(), anyString(), anyString());
    }

    @Test
    void rejectsCorruptUnknownSchemaAndDuplicateJsonFieldsWithoutWriting() throws Exception {
        for (String raw : List.of("{", "{}", bootstrap().replace("\"schemaVersion\" : 1", "\"schemaVersion\" : 2"),
                bootstrap().replace("\"schemaVersion\" : 1", "\"schemaVersion\" : 1, \"schemaVersion\" : 1"))) {
            when(client.getConfig(DATA_ID, GROUP, 3000)).thenReturn(raw);
            assertThrows(IllegalArgumentException.class, () -> publisher.publish(manifest(1)));
        }
        verify(client, never()).publishConfigCas(anyString(), anyString(), anyString(), anyString(), anyString());
    }

    @Test
    void rejectsWrongServiceAndLocalBootstrapRevision() throws Exception {
        when(client.getConfig(DATA_ID, GROUP, 3000)).thenReturn(NacosGatewayApiPublisher.encode(
                new GatewayApiManifest(1, "other-service", 0, List.of())));
        assertThrows(IllegalStateException.class, () -> publisher.publish(manifest(1)));
        assertThrows(IllegalArgumentException.class, () -> publisher.publish(
                new GatewayApiManifest(1, "group-buy-market-order", 0, List.of())));
    }

    @Test
    void simultaneousInstancesConvergeToOneSuccessfulCasWrite() throws Exception {
        AtomicReference<String> stored = new AtomicReference<>(bootstrap());
        AtomicInteger writes = new AtomicInteger();
        when(client.getConfig(DATA_ID, GROUP, 3000)).thenAnswer(call -> stored.get());
        when(client.publishConfigCas(eq(DATA_ID), eq(GROUP), anyString(), anyString(), eq("json")))
                .thenAnswer(call -> {
                    String existing = stored.get();
                    if (!NacosGatewayApiPublisher.md5(existing).equals(call.getArgument(3))) return false;
                    boolean won = stored.compareAndSet(existing, call.getArgument(2));
                    if (won) writes.incrementAndGet();
                    return won;
                });
        try (var executor = Executors.newFixedThreadPool(4)) {
            List<Callable<NacosGatewayApiPublisher.PublicationResult>> instances = new ArrayList<>();
            for (int i = 0; i < 4; i++) instances.add(() -> publisher.publish(manifest(1)));
            for (var result : executor.invokeAll(instances)) assertNotNull(result.get(10, TimeUnit.SECONDS));
        }
        assertEquals(1, writes.get());
        assertEquals(manifest(1), NacosGatewayApiPublisher.decode(stored.get()));
    }

    @Test
    void retrySettingsHaveNoArbitraryUpperLimitButStillRequireValidValues() {
        assertDoesNotThrow(() -> new NacosGatewayApiPublisher(client, GROUP, 3000, 11, 6000));
        assertThrows(IllegalArgumentException.class,
                () -> new NacosGatewayApiPublisher(client, GROUP, 3000, 0, 0));
        assertThrows(IllegalArgumentException.class,
                () -> new NacosGatewayApiPublisher(client, GROUP, 3000, 3, -1));
    }
}
