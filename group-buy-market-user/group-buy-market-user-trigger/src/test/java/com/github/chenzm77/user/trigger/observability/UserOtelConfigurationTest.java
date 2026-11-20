package com.github.chenzm77.user.trigger.observability;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.xml.sax.InputSource;

import javax.xml.xpath.XPathFactory;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;

class UserOtelConfigurationTest {
    @Test
    void userSignalDestinationsAreExplicit() throws Exception {
        Path root = projectRoot();
        Properties configuration = read(root.resolve("deploy/observability/otel/user.properties"));

        assertThat(configuration.getProperty("otel.service.name")).isEqualTo("group-buy-market-user");
        assertThat(configuration.getProperty("otel.traces.exporter")).isEqualTo("otlp");
        assertThat(configuration.getProperty("otel.exporter.otlp.traces.protocol")).isEqualTo("http/protobuf");
        assertThat(configuration.getProperty("otel.exporter.otlp.traces.endpoint"))
                .isEqualTo("http://127.0.0.1:4318/v1/traces");
        assertThat(configuration.getProperty("otel.metrics.exporter")).isEqualTo("prometheus");
        assertThat(configuration.getProperty("otel.exporter.prometheus.host")).isEqualTo("127.0.0.1");
        assertThat(configuration.getProperty("otel.exporter.prometheus.port")).isEqualTo("9464");
        assertThat(configuration.getProperty("otel.logs.exporter")).isEqualTo("none");
        assertThat(configuration.getProperty("otel.instrumentation.logback-mdc.enabled")).isEqualTo("true");
        assertThat(configuration.getProperty("otel.instrumentation.logback-appender.enabled")).isEqualTo("false");
        assertThat(configuration.getProperty("otel.traces.sampler")).isEqualTo("parentbased_always_on");
        assertThat(Files.readString(root.resolve("deploy/observability/prometheus/prometheus.yml")))
                .contains("job_name: group-buy-market-user", "targets: [\"user:9464\"]", "metrics_path: /metrics");
    }

    @ParameterizedTest
    @ValueSource(strings = {"user", "auth", "goods", "inventory", "groupbuy", "order",
            "payment", "fulfillment", "refund", "search", "marketing", "media"})
    void everyServiceUsesTheSameAgentPolicyWithItsOwnReleaseIdentity(String service) throws Exception {
        Path root = projectRoot();
        Path directory = root.resolve("deploy/observability/otel");
        String serviceName = "group-buy-market-" + service;
        Properties expected = read(directory.resolve("user.properties"));
        expected.setProperty("otel.service.name", serviceName);
        try (InputStream pom = Files.newInputStream(root.resolve(serviceName).resolve("pom.xml"))) {
            String version = XPathFactory.newInstance().newXPath()
                    .evaluate("/*/*[local-name()='version']", new InputSource(pom));
            assertThat(version).isNotBlank();
            expected.setProperty("otel.resource.attributes",
                    "service.namespace=group-buy-market,service.version=" + version + ",deployment.environment.name=dev");
        }
        Properties actual = read(directory.resolve(service + ".properties"));

        assertThat(actual).isEqualTo(expected);
    }

    static Path projectRoot() {
        Path root = Path.of("").toAbsolutePath();
        while (root != null && !Files.isDirectory(root.resolve("deploy/observability"))) root = root.getParent();
        assertThat(root).as("project root containing observability configuration").isNotNull();
        return root;
    }

    private Properties read(Path path) throws Exception {
        Properties properties = new Properties();
        try (InputStream input = Files.newInputStream(path)) {
            properties.load(input);
        }
        return properties;
    }
}
