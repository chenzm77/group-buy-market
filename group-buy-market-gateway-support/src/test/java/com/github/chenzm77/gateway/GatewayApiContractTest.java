package com.github.chenzm77.gateway;

import com.github.chenzm77.common.gateway.GatewayAccess;
import com.github.chenzm77.common.gateway.GatewayApi;
import com.github.chenzm77.common.gateway.GatewayApiManifest;
import com.github.chenzm77.common.gateway.GatewayHttpMethod;
import com.github.chenzm77.common.gateway.GatewayPlugin;
import com.github.chenzm77.common.gateway.GatewayRoute;
import org.apache.dubbo.common.URL;
import org.apache.dubbo.config.ServiceConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.xml.sax.InputSource;
import javax.xml.xpath.XPathFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** 对十二个真实 RPC 接口验证允许开放的完整清单，不启动数据库或注册中心。 */
class GatewayApiContractTest {
    static Stream<Arguments> contracts() {
        return Stream.of(
                Arguments.of("auth", "com.github.chenzm77.auth.api.IAuthService", List.of("POST /api/auth/verify-code PUBLIC sendVerifyCode", "POST /api/auth/login PUBLIC login", "POST /api/auth/refresh PUBLIC refresh", "POST /api/auth/logout PUBLIC logout")),
                Arguments.of("user", "com.github.chenzm77.user.api.IUserService", List.of("GET /api/users/profile LOGIN getProfile", "PATCH /api/users/profile LOGIN updateProfile", "GET /api/users/addresses LOGIN listAddresses", "POST /api/users/addresses LOGIN addAddress", "PUT /api/users/addresses/update LOGIN updateAddress", "DELETE /api/users/addresses/delete LOGIN deleteAddress", "POST /api/users/addresses/default LOGIN setDefaultAddress", "POST /api/admin/users/ban ADMIN banUser")),
                Arguments.of("goods", "com.github.chenzm77.goods.api.IGoodsService", List.of("GET /api/goods/detail OPTIONAL_LOGIN queryProductDetail", "POST /api/admin/goods/spus/create ADMIN createSpu", "PUT /api/admin/goods/spus/update ADMIN updateSpu", "PUT /api/admin/goods/spus/specs ADMIN replaceSpuSpecs", "DELETE /api/admin/goods/spus/delete ADMIN deleteSpu", "POST /api/admin/goods/skus/create ADMIN createSku", "PUT /api/admin/goods/skus/update ADMIN updateSku", "DELETE /api/admin/goods/skus/delete ADMIN deleteSku", "POST /api/admin/goods/activities/create ADMIN createActivity", "PUT /api/admin/goods/activities/update ADMIN updateActivity", "DELETE /api/admin/goods/activities/delete ADMIN deleteActivity", "POST /api/admin/goods/activity-items/create ADMIN createActivityItem", "PUT /api/admin/goods/activity-items/update ADMIN updateActivityItem", "DELETE /api/admin/goods/activity-items/delete ADMIN deleteActivityItem")),
                Arguments.of("inventory", "com.github.chenzm77.inventory.api.IInventoryService",
                        List.of("PUT /api/admin/inventory/stock ADMIN setSkuStock")),
                Arguments.of("groupbuy", "com.github.chenzm77.groupbuy.api.IGroupBuyService", List.of()),
                Arguments.of("marketing", "com.github.chenzm77.marketing.api.IMarketingService", List.of("POST /api/marketing/draw LOGIN draw",
                        "GET /api/marketing/wheel PUBLIC getHomepageWheel",
                        "GET /api/marketing/wheel/remaining LOGIN getRemainingDraws",
                        "POST /api/admin/marketing/coupon-templates ADMIN createCouponTemplate",
                        "POST /api/admin/marketing/wheels ADMIN createLotteryActivity",
                        "POST /api/admin/marketing/wheels/stop ADMIN stopLotteryActivity")),
                Arguments.of("order", "com.github.chenzm77.order.api.IOrderService", List.of("POST /api/orders/create LOGIN createOrder", "GET /api/orders/detail LOGIN queryOrder", "POST /api/orders/cancel LOGIN cancelOrder")),
                Arguments.of("payment", "com.github.chenzm77.payment.api.IPaymentService", List.of("POST /api/payments/create LOGIN createPayment", "GET /api/payments/detail LOGIN queryPayment", "POST /api/payments/alipay/notify PUBLIC handleAlipayNotify")),
                Arguments.of("fulfillment", "com.github.chenzm77.fulfillment.api.IFulfillmentService", List.of("POST /api/admin/fulfillments/ship ADMIN shipFulfillment", "POST /api/admin/fulfillments/arrive ADMIN arriveFulfillment", "GET /api/admin/fulfillments/detail ADMIN queryFulfillment",
                        "GET /api/admin/fulfillments/list ADMIN listFulfillments",
                        "GET /api/fulfillments/detail LOGIN queryMyFulfillment",
                        "POST /api/fulfillments/receive LOGIN receiveFulfillment")),
                Arguments.of("refund", "com.github.chenzm77.refund.api.IRefundService", List.of("POST /api/refunds/apply LOGIN applyForRefundOrder", "POST /api/admin/refunds/approve ADMIN approveRefund", "POST /api/admin/refunds/reject ADMIN rejectRefund", "POST /api/refunds/ship LOGIN shipRefundGoods", "POST /api/admin/refunds/confirm-return ADMIN confirmReturnReceived", "GET /api/refunds/detail LOGIN queryRefund",
                        "GET /api/admin/refunds/list ADMIN listRefunds", "GET /api/admin/refunds/detail ADMIN queryAdminRefund",
                        "POST /api/admin/refunds/retry ADMIN retryRefund")),
                Arguments.of("search", "com.github.chenzm77.search.api.ISearchService", List.of("GET /api/search/products PUBLIC searchProducts")),
                Arguments.of("media", "com.github.chenzm77.media.api.IMediaService", List.of("POST /api/media/uploads/create LOGIN createUpload", "POST /api/media/uploads/confirm LOGIN confirmUpload", "POST /api/media/download-url LOGIN createDownloadUrl", "DELETE /api/media/assets/delete LOGIN deleteAsset"))
        );
    }

    @ParameterizedTest(name = "{0} gateway contract")
    @MethodSource("contracts")
    void scansExactlyThePublicContractAndSerializesIt(String service, String interfaceName, List<String> expected) throws Exception {
        Class<?> contract = Class.forName(interfaceName);
        String serviceVersion = verifyApiCoordinates(service);
        String dubboVersion = serviceVersion;
        assertEquals("com.github.chenzm77." + service + ".api", contract.getPackageName());
        GatewayApiManifest manifest = scan(service, interfaceName, serviceVersion, dubboVersion);
        List<String> actual = manifest.getRoutes().stream().map(route ->
                route.getHttpMethod() + " " + route.getPath() + " " + route.getAccess() + " " + route.getBackend().dubbo().methodName())
                .sorted().toList();
        assertEquals(expected.stream().sorted().toList(), actual);
        assertEquals(manifest, NacosGatewayApiPublisher.decode(NacosGatewayApiPublisher.encode(manifest)));
        for (GatewayRoute route : manifest.getRoutes()) {
            assertTrue(route.getBehavior().afterAuthorize().isEmpty(), route.routeKey());
            assertEquals(interfaceName, route.getBackend().dubbo().interfaceName());
            assertEquals("resolved-group", route.getBackend().dubbo().dubboGroup());
            assertEquals(dubboVersion, route.getBackend().dubbo().dubboVersion());
            assertTrue(route.getBackend().dubbo().parameterTypes().size() <= 1);
            for (String parameterType : route.getBackend().dubbo().parameterTypes()) {
                Class<?> parameterClass = Class.forName(parameterType);
                assertEquals(contract.getPackageName() + ".dto", parameterClass.getPackageName(), parameterType);
                assertTrue(parameterClass.getSimpleName().endsWith("DTO"), parameterType);
            }
        }
    }

    interface EarlyCheckApi {
        @GatewayApi(path = "/api/test/check", method = GatewayHttpMethod.GET, access = GatewayAccess.LOGIN,
                afterAuthorize = @GatewayPlugin(name = "test-after-authorize.v1"))
        void check();
    }

    @Test
    void publishesAfterAuthorizeInItsOwnStage() throws Exception {
        GatewayApiManifest manifest = scan("test", EarlyCheckApi.class.getName(), "1.0.0", "1.0.0");
        var behavior = NacosGatewayApiPublisher.decode(NacosGatewayApiPublisher.encode(manifest))
                .getRoutes().getFirst().getBehavior();
        assertEquals(1, behavior.afterAuthorize().size());
        assertEquals("test-after-authorize.v1", behavior.afterAuthorize().getFirst().name());
        assertTrue(behavior.beforeInvoke().isEmpty());
    }

    @Test
    void differentServicesMayPublishTheSameHttpEntry() throws Exception {
        var first = scan("first", EarlyCheckApi.class.getName(), "1.0.0", "1.0.0");
        var second = scan("second", EarlyCheckApi.class.getName(), "1.0.0", "1.0.0");
        assertNotEquals(first.getServiceName(), second.getServiceName());
        assertEquals(first.getRoutes().getFirst().routeKey(), second.getRoutes().getFirst().routeKey());
    }

    private String verifyApiCoordinates(String service) throws Exception {
        Path base = Path.of(System.getProperty("basedir", ".")).toAbsolutePath();
        Path root = Files.isDirectory(base.resolve("deploy/nacos")) ? base : base.getParent();
        Path serviceDirectory = root.resolve("group-buy-market-" + service);
        String apiModule = "group-buy-market-" + service + "-api";
        var xpath = XPathFactory.newInstance().newXPath();
        try (var parent = Files.newInputStream(serviceDirectory.resolve("pom.xml"));
             var api = Files.newInputStream(serviceDirectory.resolve(apiModule).resolve("pom.xml"))) {
            String serviceVersion = xpath.evaluate("/*/*[local-name()='version']", new InputSource(parent));
            var apiPom = new InputSource(api);
            var document = javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(apiPom);
            assertEquals(apiModule, xpath.evaluate("/project/artifactId", document));
            assertEquals("group-buy-market", xpath.evaluate("/project/parent/artifactId", document));
            assertFalse(xpath.evaluate("/project/version", document).isBlank(), apiModule);
            return serviceVersion;
        }
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private GatewayApiManifest scan(String service, String interfaceName, String serviceVersion, String dubboVersion) throws Exception {
        ServiceConfig<?> config = mock(ServiceConfig.class);
        doReturn(Class.forName(interfaceName)).when(config).getInterfaceClass();
        when(config.isExported()).thenReturn(true);
        when(config.getExportedUrls()).thenReturn(List.of(URL.valueOf(
                "dubbo://127.0.0.1:20880/" + interfaceName + "?group=resolved-group&version=" + dubboVersion)));
        return new GatewayApiScanner().scan(List.of(config), "group-buy-market-" + service, serviceVersion);
    }
}
