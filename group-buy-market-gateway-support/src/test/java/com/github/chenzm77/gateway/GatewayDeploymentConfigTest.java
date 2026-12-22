package com.github.chenzm77.gateway;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.yaml.snakeyaml.Yaml;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class GatewayDeploymentConfigTest {
    private Path root() {
        Path current = Path.of(System.getProperty("basedir", ".")).toAbsolutePath();
        return Files.isDirectory(current.resolve("deploy/nacos")) ? current : current.getParent();
    }

    @ParameterizedTest
    @ValueSource(strings = {"agent", "live"})
    void gatewayExamplesUseSharedContract(String project) throws Exception {
        var directory = root().resolve("group-buy-market-gateway/examples").resolve(project).resolve("nacos");
        var manifest = NacosGatewayApiPublisher.decode(Files.readString(
                directory.resolve(project + "-gateway-api-1.0.0.json")));
        assertEquals(project + ".example", manifest.getRoutes().getFirst().getHost());
        assertEquals(manifest, NacosGatewayApiPublisher.decode(NacosGatewayApiPublisher.encode(manifest)));
    }

    @Test
    void bootstrapContainsEmptyCatalogAndExplicitTrafficConfig() throws Exception {
        Path gateway = root().resolve("deploy/nacos/configs/gateway");
        var catalog = NacosGatewayApiPublisher.decodeCatalog(Files.readString(
                gateway.resolve("group-buy-market-gateway-catalog.json")));
        assertEquals(2, catalog.getSchemaVersion());
        assertTrue(catalog.getDataIds().isEmpty());
        try (var files = Files.list(gateway)) {
            assertEquals(java.util.List.of("group-buy-market-gateway-catalog.json", "group-buy-market-gateway-traffic.json"),
                    files.filter(Files::isRegularFile).map(path -> path.getFileName().toString()).sorted().toList());
        }
        Map<String, Object> traffic = new Yaml().load(Files.readString(
                gateway.resolve("group-buy-market-gateway-traffic.json")));
        assertEquals(2, traffic.get("schemaVersion"));
        assertEquals(Map.of(), traffic.get("services"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"auth", "user", "goods", "inventory", "groupbuy", "marketing", "order",
            "payment", "fulfillment", "refund", "search", "media"})
    @SuppressWarnings("unchecked")
    void gatewayConfigurationComesFromTheImportedServiceConfig(String service) throws Exception {
        String name = "group-buy-market-" + service;
        Map<String, Object> local = new Yaml().load(Files.readString(root().resolve(
                name + "/" + name + "-trigger/src/main/resources/application.yml")));
        Map<String, Object> deploy = new Yaml().load(Files.readString(root().resolve(
                "deploy/nacos/configs/services/" + name + ".yaml")));
        assertFalse(local.containsKey("gateway-api"));
        Map<String, Object> spring = (Map<String, Object>) local.get("spring");
        Map<String, Object> imports = (Map<String, Object>) spring.get("config");
        assertTrue(((java.util.List<String>) imports.get("import")).contains("nacos:" + name + ".yaml"));
        Map<String, Object> config = (Map<String, Object>) deploy.get("gateway-api");
        assertNotNull(config);
        assertEquals("${GATEWAY_API_ENABLED:true}", config.get("enabled"));
        Map<String, Object> nacos = (Map<String, Object>) config.get("nacos");
        assertEquals("${NACOS_NAMESPACE:group-buy-market-dev}", nacos.get("namespace"));
        assertEquals("${NACOS_GROUP:GROUP_BUY_MARKET}", nacos.get("group"));
        assertEquals(16, nacos.get("max-attempts"));
    }
}
