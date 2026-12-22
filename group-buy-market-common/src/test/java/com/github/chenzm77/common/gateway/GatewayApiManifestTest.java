package com.github.chenzm77.common.gateway;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class GatewayApiManifestTest {
    @Test
    void usesOrdinaryClassesWithGettersAndValueEquality() {
        assertFalse(GatewayRoute.class.isRecord());
        assertFalse(GatewayApiManifest.class.isRecord());
        GatewayRoute first = route("/api/orders/detail", GatewayHttpMethod.GET);
        GatewayRoute second = route("/api/orders/detail", GatewayHttpMethod.GET);
        assertEquals(first, second);
        assertEquals(first.hashCode(), second.hashCode());
        GatewayApiManifest left = new GatewayApiManifest(3, "order", "1.0.0", List.of(first));
        GatewayApiManifest right = new GatewayApiManifest(3, "order", "1.0.0", List.of(second));
        assertEquals(3, left.getSchemaVersion());
        assertEquals("order", left.getServiceName());
        assertEquals("1.0.0", left.getServiceVersion());
        assertEquals(left, right);
        assertEquals(left.hashCode(), right.hashCode());
    }

    private GatewayRoute route(String path, GatewayHttpMethod method) {
        return new GatewayRoute(path, method, GatewayAccess.LOGIN, "sample.OrderService", "", "1.0.0",
                "query", List.of("sample.QueryDTO"));
    }

    @Test
    void sortsRoutesAndCopiesListsForIdenticalInstanceSnapshots() {
        List<GatewayRoute> input = new ArrayList<>(List.of(
                route("/api/orders/detail", GatewayHttpMethod.GET),
                route("/api/orders/create", GatewayHttpMethod.POST)));
        GatewayApiManifest manifest = new GatewayApiManifest(3, "group-buy-market-order", "1.0.0", input);
        input.clear();
        assertEquals(2, manifest.getRoutes().size());
        assertEquals("/api/orders/create", manifest.getRoutes().getFirst().getPath());
        assertEquals("group-buy-market-order-gateway-api-1.0.0.json", manifest.dataId());
        assertThrows(UnsupportedOperationException.class, () -> manifest.getRoutes().clear());
    }

    @Test
    void duplicateMethodAndPathAreRejectedButDifferentHttpMethodsAreDistinct() {
        GatewayRoute get = route("/api/orders/detail", GatewayHttpMethod.GET);
        assertThrows(IllegalArgumentException.class,
                () -> new GatewayApiManifest(3, "order", "1.0.0", List.of(get, get)));
        assertEquals(2, new GatewayApiManifest(3, "order", "1.0.0",
                List.of(get, route("/api/orders/detail", GatewayHttpMethod.POST))).getRoutes().size());
    }

    @Test
    void independentVersionsCanHaveIdenticalRoutesOrNoPublicRoutes() {
        assertEquals("order-gateway-api-1.0.0.json", new GatewayApiManifest(3, "order", "1.0.0", List.of()).dataId());
        var manifest = new GatewayApiManifest(3, "order", "2.0.0",
                List.of(route("/api/orders/detail", GatewayHttpMethod.GET)));
        assertEquals("order-gateway-api-2.0.0.json", manifest.dataId());
        assertEquals("1.0.0", manifest.getRoutes().getFirst().getBackend().dubbo().dubboVersion());
    }

    @Test
    void rejectsUnsupportedSchemaAndInvalidIdentity() {
        assertThrows(IllegalArgumentException.class, () -> new GatewayApiManifest(1, "order", "1.0.0", List.of()));
        for (String version : List.of("", "*", "${version}", "1", "../1.0.0", " 1.0.0", "1.0.0+build")) {
            assertThrows(IllegalArgumentException.class, () -> new GatewayApiManifest(3, "order", version, List.of()));
        }
        assertThrows(IllegalArgumentException.class, () -> new GatewayApiManifest(3, "../order", "1.0.0", List.of()));
        assertTrue(GatewayApiManifest.isVersionedDataId("user-gateway-api-1.1.0-rc.1.json"));
        assertFalse(GatewayApiManifest.isVersionedDataId("user-gateway-api.json"));
    }

    @Test
    void catalogIsAnImmutableSortedSetOfVersionedDataIds() {
        String first = "user-gateway-api-1.0.0.json";
        String second = "user-gateway-api-2.0.0.json";
        GatewayApiCatalog empty = new GatewayApiCatalog(2, List.of());
        GatewayApiCatalog both = empty.including(second).including(first);
        assertTrue(empty.getDataIds().isEmpty());
        assertEquals(List.of(first, second), both.getDataIds());
        assertSame(both, both.including(first));
        assertThrows(UnsupportedOperationException.class, () -> both.getDataIds().clear());
        assertThrows(IllegalArgumentException.class, () -> new GatewayApiCatalog(2, List.of(first, first)));
        assertThrows(IllegalArgumentException.class, () -> empty.including("user-gateway-api.json"));
        assertThrows(IllegalArgumentException.class, () -> new GatewayApiCatalog(1, List.of()));
    }

    @Test
    void routesCanSharePathsAcrossHostsAndForwardParameters() {
        var ws = new GatewayBackend("http", null, new GatewayBackend.Http("/rooms/{roomId}", "websocket", 5000));
        var first = new GatewayRoute("live.example", "/ws/{roomId}", GatewayHttpMethod.GET,
                GatewayAccess.PUBLIC, ws, GatewayBehavior.httpForward());
        var second = new GatewayRoute("other.example", "/ws/{roomId}", GatewayHttpMethod.GET,
                GatewayAccess.PUBLIC, ws, GatewayBehavior.httpForward());
        assertEquals(2, new GatewayApiManifest(3, "live", "1.0.0", List.of(first, second)).getRoutes().size());
        assertThrows(IllegalArgumentException.class, () -> new GatewayRoute("/ws/{wrong}", GatewayHttpMethod.GET,
                GatewayAccess.PUBLIC, ws, GatewayBehavior.httpForward()));
    }

    @Test
    void rejectsAmbiguousPathsAndUnresolvedCoordinates() {
        for (String invalid : List.of("/api/orders/{id}", "/api/orders/", "/api/orders?x=1", "orders", "/api/../x", "/rooms/**/events")) {
            assertThrows(IllegalArgumentException.class, () -> route(invalid, GatewayHttpMethod.GET));
        }
        assertThrows(IllegalArgumentException.class, () -> new GatewayRoute("/api/orders/detail",
                GatewayHttpMethod.GET, GatewayAccess.LOGIN, "sample.OrderService", "", "${version}",
                "query", List.of()));
    }

    @Test
    void permissionAndHttpMethodMustBeExplicit() {
        assertThrows(NullPointerException.class, () -> route("/api/orders/detail", null));
        assertThrows(NullPointerException.class, () -> new GatewayRoute("/api/orders/detail",
                GatewayHttpMethod.GET, null, "sample.OrderService", "", "1.0.0", "query", List.of()));
        assertArrayEquals(new GatewayAccess[]{GatewayAccess.PUBLIC, GatewayAccess.OPTIONAL_LOGIN, GatewayAccess.LOGIN, GatewayAccess.ADMIN},
                GatewayAccess.values());
    }
}
