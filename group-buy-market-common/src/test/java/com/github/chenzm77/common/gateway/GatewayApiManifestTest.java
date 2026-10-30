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
        GatewayApiManifest left = new GatewayApiManifest(1, "order", 1, List.of(first));
        GatewayApiManifest right = new GatewayApiManifest(1, "order", 1, List.of(second));
        assertEquals(1, left.getSchemaVersion());
        assertEquals("order", left.getServiceName());
        assertEquals(1L, left.getReleaseRevision());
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
        GatewayApiManifest manifest = new GatewayApiManifest(1, "group-buy-market-order", 1, input);
        input.clear();
        assertEquals(2, manifest.getRoutes().size());
        assertEquals("/api/orders/create", manifest.getRoutes().getFirst().getPath());
        assertEquals("group-buy-market-order-gateway-api.json", manifest.dataId());
        assertThrows(UnsupportedOperationException.class, () -> manifest.getRoutes().clear());
    }

    @Test
    void duplicateMethodAndPathAreRejectedButDifferentHttpMethodsAreDistinct() {
        GatewayRoute get = route("/api/orders/detail", GatewayHttpMethod.GET);
        assertThrows(IllegalArgumentException.class,
                () -> new GatewayApiManifest(1, "order", 1, List.of(get, get)));
        assertEquals(2, new GatewayApiManifest(1, "order", 1,
                List.of(get, route("/api/orders/detail", GatewayHttpMethod.POST))).getRoutes().size());
    }

    @Test
    void zeroRevisionIsOnlyAnEmptyBootstrapAndPositiveRevisionCanRemoveAllRoutes() {
        assertTrue(new GatewayApiManifest(1, "order", 0, List.of()).getRoutes().isEmpty());
        assertThrows(IllegalArgumentException.class, () -> new GatewayApiManifest(1, "order", 0,
                List.of(route("/api/orders/detail", GatewayHttpMethod.GET))));
        assertTrue(new GatewayApiManifest(1, "order", 2, List.of()).getRoutes().isEmpty());
    }

    @Test
    void rejectsUnsupportedSchemaRevisionAndServiceName() {
        assertThrows(IllegalArgumentException.class, () -> new GatewayApiManifest(2, "order", 1, List.of()));
        assertThrows(IllegalArgumentException.class, () -> new GatewayApiManifest(1, "order", -1, List.of()));
        assertThrows(IllegalArgumentException.class, () -> new GatewayApiManifest(1, "../order", 1, List.of()));
    }

    @Test
    void rejectsAmbiguousPathsAndUnresolvedCoordinates() {
        for (String invalid : List.of("/api/orders/{id}", "/api/orders/", "/api/orders?x=1", "/orders")) {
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
                GatewayHttpMethod.GET, null, "sample.OrderService", "", "", "query", List.of()));
        assertArrayEquals(new GatewayAccess[]{GatewayAccess.PUBLIC, GatewayAccess.OPTIONAL_LOGIN, GatewayAccess.LOGIN, GatewayAccess.ADMIN},
                GatewayAccess.values());
    }
}
