package com.github.chenzm77.common.architecture;

import org.junit.jupiter.api.Test;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import javax.xml.parsers.DocumentBuilderFactory;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 固定项目边界：app 可以使用内部 Command/Query/Result 和领域模型，
 * 不直接依赖 RPC API；DTO 与内部模型的转换由 trigger 的 RPC 适配器承担。
 */
class ApplicationLayerBoundaryTest {
    private static final List<String> SERVICES = List.of("user", "auth", "goods", "inventory",
            "groupbuy", "order", "payment", "fulfillment", "refund", "search", "marketing", "media");
    private static final Pattern RPC_API = Pattern.compile("\\bcom\\.github\\.chenzm77\\.\\w+\\.api\\.");

    @Test
    void applicationSourcesDoNotReferenceRpcApiTypes() throws Exception {
        Path root = repositoryRoot();
        List<String> violations = new ArrayList<>();
        for (String service : SERVICES) {
            Path source = appRoot(root, service).resolve("src/main/java");
            try (var files = Files.walk(source)) {
                for (Path file : files.filter(p -> p.toString().endsWith(".java")).toList()) {
                    if (RPC_API.matcher(Files.readString(file)).find()) {
                        violations.add(root.relativize(file).toString());
                    }
                }
            }
        }
        assertTrue(violations.isEmpty(), () -> "RPC API 类型泄漏到应用层：" + violations);
    }

    @Test
    void applicationModulesDoNotDeclareRpcApiDependencies() throws Exception {
        Path root = repositoryRoot();
        List<String> violations = new ArrayList<>();
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setExpandEntityReferences(false);
        for (String service : SERVICES) {
            Path pom = appRoot(root, service).resolve("pom.xml");
            Element project = factory.newDocumentBuilder().parse(pom.toFile()).getDocumentElement();
            // 只检查当前模块的直接依赖，不把父级的版本管理误当成引入依赖。
            for (Node child = project.getFirstChild(); child != null; child = child.getNextSibling()) {
                if (!(child instanceof Element dependencies) || !"dependencies".equals(child.getNodeName())) {
                    continue;
                }
                var artifacts = dependencies.getElementsByTagName("artifactId");
                for (int i = 0; i < artifacts.getLength(); i++) {
                    String artifact = artifacts.item(i).getTextContent().trim();
                    if (artifact.startsWith("group-buy-market-") && artifact.endsWith("-api")) {
                        violations.add(service + " -> " + artifact);
                    }
                }
            }
        }
        assertTrue(violations.isEmpty(), () -> "应用层直接依赖 RPC API：" + violations);
    }

    private Path appRoot(Path root, String service) {
        return root.resolve("group-buy-market-" + service).resolve("group-buy-market-" + service + "-app");
    }

    private Path repositoryRoot() {
        Path current = Path.of("").toAbsolutePath();
        while (current != null) {
            if (Files.isDirectory(current.resolve("group-buy-market-common"))
                    && Files.isRegularFile(current.resolve("pom.xml"))) {
                return current;
            }
            current = current.getParent();
        }
        throw new IllegalStateException("未找到 group-buy-market 仓库根目录");
    }
}
