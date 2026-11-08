package com.github.chenzm77.gateway;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.chenzm77.common.gateway.GatewayApiManifest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.yaml.snakeyaml.Yaml;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import static org.junit.jupiter.api.Assertions.*;

class GatewayDeploymentConfigTest {
    private static final String[] SERVICES = {
            "auth", "user", "goods", "inventory", "groupbuy", "marketing",
            "order", "payment", "fulfillment", "refund", "search", "media"
    };

    private Path root() {
        Path current = Path.of(System.getProperty("basedir", ".")).toAbsolutePath();
        return Files.isDirectory(current.resolve("deploy/nacos")) ? current : current.getParent();
    }

    @Test
    void catalogAndTwelveBootstrapFilesAreCompleteAndConsistent() throws Exception {
        Path gateway = root().resolve("deploy/nacos/configs/gateway");
        JsonNode catalog = new ObjectMapper().readTree(Files.readString(
                gateway.resolve("group-buy-market-gateway-catalog.json")));
        assertEquals(1, catalog.get("schemaVersion").asInt());
        Set<String> actual = new HashSet<>();
        for (JsonNode id : catalog.get("dataIds")) assertTrue(actual.add(id.asText()));
        assertEquals(SERVICES.length, actual.size());
        for (String service : SERVICES) {
            String name = "group-buy-market-" + service;
            String dataId = name + "-gateway-api.json";
            assertTrue(actual.contains(dataId));
            GatewayApiManifest bootstrap = NacosGatewayApiPublisher.decode(Files.readString(gateway.resolve(dataId)));
            assertEquals(name, bootstrap.getServiceName());
            assertEquals(dataId, bootstrap.dataId());
            assertEquals(0, bootstrap.getReleaseRevision());
            assertTrue(bootstrap.getRoutes().isEmpty());
        }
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
        assertEquals(3, nacos.get("max-attempts"));
    }
}
