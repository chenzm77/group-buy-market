# 网关契约发布公共设施

普通 Java JAR，负责业务服务启动时发布本版本完整契约并登记发现目录。

- `common.gateway.GatewayApiManifest`：服务名、服务版本和完整路由，schema 3。
- `common.gateway.GatewayApiCatalog`：已发布版本的 DataId 集合，schema 2，不决定流量。
- `GatewayApiScanner`：读取真实 Dubbo 导出信息，检查服务版本与每个导出接口一致。
- `NacosGatewayApiPublisher`：先创建不可变版本契约，再 CAS 合并 catalog；有限重试，不选主。
- `GatewayApiRegistration`：收口本服务的启动事件与发布结果；只有两个阶段都成功才记录 ready。
- 各服务 `trigger.Application.SERVICE_VERSION`：唯一发布版本来源，RPC 注解和注册入口共同引用。

同版本同内容幂等，不同内容拒绝；不同版本分别保存。实例退出不删除配置。发布失败记录日志、不阻止业务服务启动；下一次启动可补登记已发布的契约。

十二个服务的 Java 发布端使用 schema 3，Go 网关兼容读取 schema 2/3；网关支持多版本加载和显式默认版本选择及指定用户/稳定比例灰度。流量配置由网关使用者维护，发布器不修改默认版本或灰度规则。

配置示例、创建并发语义和分阶段切换步骤见 [网关契约说明](../deploy/nacos/GATEWAY-API.md)。

`@GatewayApi` 可声明三个适配器及 access/beforeInvoke/response 组件。HTTP 路由通过 `GatewayRouteContributor` Bean 加入同一启动发布；HTTP Server 与实例注册由服务自己负责。完整组件表、共享样例与迁移说明见 [审查说明](../group-buy-market-gateway/REVIEW.md)。

已有 schema 2 契约不可原地覆盖为 schema 3，发布服务时使用新的 `SERVICE_VERSION` 并检查内部调用方的目标版本。
