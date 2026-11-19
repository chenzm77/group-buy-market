package com.github.chenzm77.gateway;

import com.github.chenzm77.common.gateway.GatewayRoute;
import java.util.List;

/** HTTP 等非 Dubbo 路由通过此 Bean 加入启动发布；方法执行时 HTTP 服务应已就绪。 */
@FunctionalInterface
public interface GatewayRouteContributor {
    List<GatewayRoute> routes(String serviceVersion);
}
