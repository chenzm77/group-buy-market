# 网关契约发布公共设施

普通 Java JAR，负责业务服务启动时发布本版本完整契约并登记发现目录。

- `common.gateway.GatewayApiManifest`：服务名、服务版本和完整路由，schema 3。
- `common.gateway.GatewayApiCatalog`：已发布版本的 DataId 集合，schema 2，不决定流量。
- `GatewayApiScanner`：从真实 Dubbo 导出信息中取得每条路由的接口名、group 和 Dubbo 版本。
- `NacosGatewayApiPublisher`：先创建不可变版本契约，再 CAS 合并 catalog；有限重试，不选主。
- `GatewayApiRegistration`：收口本服务的启动事件与发布结果；短重试耗尽后，暂时性故障进入后台退避重试，契约冲突直接拒绝。只有清单和目录都成功才记录 ready。
- 各服务的父 POM 定义发布号，`Application.SERVICE_VERSION` 将发布号提供给 RPC 注解和注册入口。Java API 包在自己的 POM 中声明契约版本。

同版本同内容幂等，不同内容拒绝；不同版本分别保存。实例退出不删除配置。发布失败记录日志、不阻止业务服务启动；下一次启动可补登记已发布的契约。

Java 服务与 Go 网关共用 schema 3 服务清单。网关支持多版本加载和显式默认版本选择及指定用户/稳定比例灰度。流量配置由网关使用者维护，发布器不修改默认版本或灰度规则。

配置示例、创建并发语义和分阶段切换步骤见 [网关契约说明](../deploy/nacos/GATEWAY-API.md)。

`@GatewayApi` 可声明三个适配器及 afterAuthorize/beforeInvoke/response 组件。HTTP 路由通过 `GatewayRouteContributor` Bean 加入同一启动发布；HTTP Server 与实例注册由服务自己负责。完整组件表、共享样例与发布说明见 [审查说明](../group-buy-market-gateway/REVIEW.md)。
