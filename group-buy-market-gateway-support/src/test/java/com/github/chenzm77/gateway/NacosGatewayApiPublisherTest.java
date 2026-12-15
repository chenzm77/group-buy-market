package com.github.chenzm77.gateway;

import com.alibaba.nacos.api.config.ConfigService;
import com.alibaba.nacos.api.exception.NacosException;
import com.github.chenzm77.common.gateway.*;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class NacosGatewayApiPublisherTest {
    private static final String GROUP = "GROUP_BUY_MARKET";
    private static final String CATALOG = GatewayApiCatalog.DATA_ID;
    private final ConfigService client = mock(ConfigService.class);
    private final NacosGatewayApiPublisher publisher = new NacosGatewayApiPublisher(client, GROUP, 3000, 3, 0);

    private GatewayApiManifest manifest(String version) {
        return new GatewayApiManifest(3, "group-buy-market-user", version, List.of(new GatewayRoute(
                "/api/users/profile", GatewayHttpMethod.GET, GatewayAccess.LOGIN, "sample.UserService",
                "", version, "getProfile", List.of())));
    }

    /** 模拟已核实的 Nacos 存储语义：不存在时唯一键 INSERT，存在时 MD5 条件 UPDATE。 */
    private Map<String, String> storage() throws Exception {
        Map<String, String> stored = new ConcurrentHashMap<>();
        when(client.getConfig(anyString(), eq(GROUP), eq(3000L)))
                .thenAnswer(call -> stored.get(call.getArgument(0)));
        when(client.publishConfigCas(anyString(), eq(GROUP), anyString(), anyString(), eq("json")))
                .thenAnswer(call -> {
                    String id = call.getArgument(0), content = call.getArgument(2), expected = call.getArgument(3);
                    AtomicBoolean written = new AtomicBoolean();
                    stored.compute(id, (key, old) -> {
                        if (old == null || NacosGatewayApiPublisher.md5(old).equals(expected)) {
                            written.set(true);
                            return content;
                        }
                        return old;
                    });
                    return written.get();
                });
        return stored;
    }

    private List<String> catalog(Map<String, String> stored) {
        return NacosGatewayApiPublisher.decodeCatalog(stored.get(CATALOG)).getDataIds();
    }

    @Test
    void createsContractBeforeRegisteringCatalogWithoutPerVersionBootstrap() throws Exception {
        var stored = storage();
        var local = manifest("1.0.0");
        assertEquals(NacosGatewayApiPublisher.PublicationResult.PUBLISHED, publisher.publish(local));
        var order = inOrder(client);
        order.verify(client).publishConfigCas(eq(local.dataId()), eq(GROUP), anyString(),
                eq(NacosGatewayApiPublisher.CREATE_ONLY_MD5), eq("json"));
        order.verify(client).publishConfigCas(eq(CATALOG), eq(GROUP), anyString(),
                eq(NacosGatewayApiPublisher.CREATE_ONLY_MD5), eq("json"));
        assertEquals(local, NacosGatewayApiPublisher.decode(stored.get(local.dataId())));
        assertEquals(List.of(local.dataId()), catalog(stored));
        verify(client, never()).publishConfig(anyString(), anyString(), anyString(), anyString());
        verify(client, never()).removeConfig(anyString(), anyString());
    }

    @Test
    void multipleVersionsCoexistAndRepeatedRegistrationDoesNotWrite() throws Exception {
        var stored = storage();
        var first = manifest("1.0.0");
        var second = manifest("1.1.0");
        publisher.publish(second);
        publisher.publish(first); // 旧版本也可以晚于新版本登记，不比较版本大小。
        clearInvocations(client);
        assertEquals(NacosGatewayApiPublisher.PublicationResult.ALREADY_CURRENT, publisher.publish(first));
        verify(client, never()).publishConfigCas(anyString(), anyString(), anyString(), anyString(), anyString());
        assertEquals(List.of(first.dataId(), second.dataId()), catalog(stored));
        assertEquals(second, NacosGatewayApiPublisher.decode(stored.get(second.dataId())));
    }

    @Test
    void differentContentForTheSameVersionNeverOverwritesOrRegisters() throws Exception {
        var stored = storage();
        var local = manifest("1.0.0");
        var other = new GatewayApiManifest(3, local.getServiceName(), "1.0.0", List.of());
        stored.put(local.dataId(), NacosGatewayApiPublisher.encode(other));
        assertThrows(IllegalStateException.class, () -> publisher.publish(local));
        assertFalse(stored.containsKey(CATALOG));
        assertEquals(other, NacosGatewayApiPublisher.decode(stored.get(local.dataId())));
        verify(client, never()).publishConfigCas(anyString(), anyString(), anyString(), anyString(), anyString());
    }

    @Test
    void existingContractRepairsMissingCatalogRegistration() throws Exception {
        var stored = storage();
        var local = manifest("1.0.0");
        stored.put(local.dataId(), NacosGatewayApiPublisher.encode(local));
        assertEquals(NacosGatewayApiPublisher.PublicationResult.ALREADY_CURRENT, publisher.publish(local));
        assertEquals(List.of(local.dataId()), catalog(stored));
        verify(client, never()).publishConfigCas(eq(local.dataId()), anyString(), anyString(), anyString(), anyString());
    }

    @Test
    void catalogMergeUsesExactRawMd5AndPreservesOtherVersions() throws Exception {
        var stored = storage();
        String other = manifest("1.0.0").dataId();
        String raw = "  " + NacosGatewayApiPublisher.encode(new GatewayApiCatalog(2, List.of(other))) + "\n";
        stored.put(CATALOG, raw);
        publisher.publish(manifest("2.0.0"));
        verify(client).publishConfigCas(eq(CATALOG), eq(GROUP), anyString(), eq(NacosGatewayApiPublisher.md5(raw)), eq("json"));
        assertEquals(List.of(other, manifest("2.0.0").dataId()), catalog(stored));
    }

    @Test
    void catalogFailureKeepsPublishedContractAndNextInvocationRepairsIt() throws Exception {
        var local = manifest("1.0.0");
        when(client.getConfig(local.dataId(), GROUP, 3000)).thenReturn(null, NacosGatewayApiPublisher.encode(local));
        when(client.publishConfigCas(eq(local.dataId()), anyString(), anyString(), anyString(), anyString())).thenReturn(true);
        when(client.getConfig(CATALOG, GROUP, 3000)).thenThrow(new NacosException(500, "unavailable"));
        assertThrows(IllegalStateException.class, () -> publisher.publish(local));
        verify(client, times(3)).getConfig(CATALOG, GROUP, 3000);
        verify(client, never()).removeConfig(anyString(), anyString());
        doReturn(null, NacosGatewayApiPublisher.encode(new GatewayApiCatalog(2, List.of(local.dataId()))))
                .when(client).getConfig(CATALOG, GROUP, 3000);
        when(client.publishConfigCas(eq(CATALOG), anyString(), anyString(), anyString(), anyString())).thenReturn(true);
        assertEquals(NacosGatewayApiPublisher.PublicationResult.ALREADY_CURRENT, publisher.publish(local));
        verify(client, times(1)).publishConfigCas(eq(local.dataId()), anyString(), anyString(), anyString(), anyString());
    }

    @Test
    void lostAcknowledgementsAreRecoveredForBothWrites() throws Exception {
        var stored = storage();
        var local = manifest("1.0.0");
        when(client.publishConfigCas(anyString(), eq(GROUP), anyString(), anyString(), eq("json")))
                .thenAnswer(call -> {
                    stored.put(call.getArgument(0), call.getArgument(2));
                    throw new NacosException(500, "ACK lost");
                });
        assertEquals(NacosGatewayApiPublisher.PublicationResult.ALREADY_CURRENT, publisher.publish(local));
        assertEquals(List.of(local.dataId()), catalog(stored));
        verify(client, times(2)).publishConfigCas(anyString(), anyString(), anyString(), anyString(), anyString());
    }

    @Test
    void rejectedFirstCreateRereadsAndDetectsConflictingWinner() throws Exception {
        var local = manifest("1.0.0");
        var other = new GatewayApiManifest(3, local.getServiceName(), "1.0.0", List.of());
        when(client.getConfig(local.dataId(), GROUP, 3000)).thenReturn(null, NacosGatewayApiPublisher.encode(other));
        assertThrows(IllegalStateException.class, () -> publisher.publish(local));
        verify(client, times(1)).publishConfigCas(eq(local.dataId()), anyString(), anyString(),
                eq(NacosGatewayApiPublisher.CREATE_ONLY_MD5), anyString());
        verify(client, never()).getConfig(CATALOG, GROUP, 3000);
    }

    @Test
    void successfulCreateResponseStillRequiresMatchingReadback() throws Exception {
        var local = manifest("1.0.0");
        var winner = new GatewayApiManifest(3, local.getServiceName(), "1.0.0", List.of());
        when(client.getConfig(local.dataId(), GROUP, 3000)).thenReturn(null, NacosGatewayApiPublisher.encode(winner));
        when(client.publishConfigCas(eq(local.dataId()), anyString(), anyString(), anyString(), anyString())).thenReturn(true);
        assertThrows(IllegalStateException.class, () -> publisher.publish(local));
        verify(client, never()).getConfig(CATALOG, GROUP, 3000);
    }

    @Test
    void successfulCatalogResponseWithoutOwnEntryIsMergedAgain() throws Exception {
        var stored = storage();
        var local = manifest("1.0.0");
        var other = manifest("2.0.0").dataId();
        AtomicInteger calls = new AtomicInteger();
        when(client.publishConfigCas(eq(CATALOG), eq(GROUP), anyString(), anyString(), eq("json")))
                .thenAnswer(call -> {
                    if (calls.incrementAndGet() == 1) {
                        stored.put(CATALOG, NacosGatewayApiPublisher.encode(new GatewayApiCatalog(2, List.of(other))));
                    } else {
                        stored.put(CATALOG, call.getArgument(2));
                    }
                    return true;
                });
        publisher.publish(local);
        assertEquals(2, calls.get());
        assertEquals(List.of(local.dataId(), other), catalog(stored));
    }

    @Test
    void malformedOrLegacyCatalogIsNotOverwritten() throws Exception {
        var local = manifest("1.0.0");
        when(client.getConfig(local.dataId(), GROUP, 3000)).thenReturn(NacosGatewayApiPublisher.encode(local));
        for (String raw : List.of("", "{}", "{", "{\"schemaVersion\":1,\"dataIds\":[]}",
                "{\"schemaVersion\":2,\"schemaVersion\":2,\"dataIds\":[]}",
                "{\"schemaVersion\":2,\"dataIds\":[\"user-gateway-api.json\"]}")) {
            when(client.getConfig(CATALOG, GROUP, 3000)).thenReturn(raw);
            assertThrows(IllegalArgumentException.class, () -> publisher.publish(local));
        }
        verify(client, never()).publishConfigCas(anyString(), anyString(), anyString(), anyString(), anyString());
    }

    @Test
    void malformedManifestNeverTriggersCatalogRegistration() throws Exception {
        var local = manifest("1.0.0");
        for (String raw : List.of("", "{}", "{", "{\"schemaVersion\":1,\"serviceName\":\"user\",\"releaseRevision\":1,\"routes\":[]}")) {
            when(client.getConfig(local.dataId(), GROUP, 3000)).thenReturn(raw);
            assertThrows(IllegalArgumentException.class, () -> publisher.publish(local));
        }
        verify(client, never()).getConfig(CATALOG, GROUP, 3000);
    }

    @Test
    void readFailuresAndCasConflictsHaveBoundedRetries() throws Exception {
        var local = manifest("1.0.0");
        when(client.getConfig(local.dataId(), GROUP, 3000)).thenThrow(new NacosException(500, "unavailable"));
        assertThrows(IllegalStateException.class, () -> publisher.publish(local));
        verify(client, times(3)).getConfig(local.dataId(), GROUP, 3000);
        doReturn(null).when(client).getConfig(local.dataId(), GROUP, 3000);
        assertThrows(IllegalStateException.class, () -> publisher.publish(local));
        verify(client, times(3)).publishConfigCas(eq(local.dataId()), anyString(), anyString(), anyString(), anyString());
    }

    @Test
    void simultaneousDifferentVersionsDoNotLoseCatalogEntries() throws Exception {
        var stored = storage();
        int count = 12;
        var barrier = new CyclicBarrier(count);
        var reads = new AtomicInteger();
        when(client.getConfig(CATALOG, GROUP, 3000)).thenAnswer(call -> {
            String raw = stored.get(CATALOG);
            if (reads.incrementAndGet() <= count) barrier.await(10, TimeUnit.SECONDS);
            return raw;
        });
        var concurrent = new NacosGatewayApiPublisher(client, GROUP, 3000, count + 2, 0);
        try (var executor = Executors.newFixedThreadPool(count)) {
            List<Callable<NacosGatewayApiPublisher.PublicationResult>> calls = new ArrayList<>();
            for (int i = 0; i < count; i++) {
                var local = manifest("1.0." + i);
                calls.add(() -> concurrent.publish(local));
            }
            for (var result : executor.invokeAll(calls)) assertNotNull(result.get(15, TimeUnit.SECONDS));
        }
        assertEquals(count, catalog(stored).size());
        assertEquals(count + 1, stored.size());
    }

    @Test
    void sameVersionReplicasPublishOneContractAndOneCatalogEntry() throws Exception {
        var stored = storage();
        var local = manifest("1.0.0");
        try (var executor = Executors.newFixedThreadPool(6)) {
            List<Callable<NacosGatewayApiPublisher.PublicationResult>> calls = new ArrayList<>();
            for (int i = 0; i < 6; i++) calls.add(() -> publisher.publish(local));
            for (var result : executor.invokeAll(calls)) assertNotNull(result.get(10, TimeUnit.SECONDS));
        }
        assertEquals(2, stored.size());
        assertEquals(List.of(local.dataId()), catalog(stored));
    }

    @Test
    void registrationRecoversTemporaryFailureButStopsOnConflictingContract() {
        var manifest = manifest("1.0.0");
        var transientPublisher = mock(NacosGatewayApiPublisher.class);
        when(transientPublisher.publish(manifest))
                .thenThrow(new NacosGatewayApiPublisher.RetryablePublicationException("offline", null))
                .thenReturn(NacosGatewayApiPublisher.PublicationResult.PUBLISHED);
        var registration = new GatewayApiRegistration(null, null, transientPublisher,
                manifest.getServiceName(), manifest.getServiceVersion());
        try {
            registration.publish(manifest, 0);
            org.awaitility.Awaitility.await().atMost(java.time.Duration.ofSeconds(3))
                    .until(() -> registration.status() == GatewayApiRegistration.Status.PUBLISHED);
            verify(transientPublisher, times(2)).publish(manifest);
            when(transientPublisher.publish(manifest)).thenThrow(new IllegalStateException("conflict"));
            registration.publish(manifest, 0);
            assertEquals(GatewayApiRegistration.Status.REJECTED, registration.status());
            verify(transientPublisher, times(3)).publish(manifest);
        } finally {
            registration.destroy();
        }
    }
}
