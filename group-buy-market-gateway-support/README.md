# 网关接口目录公共设施

这是普通 Java JAR，不是需要部署的网关服务。它复用 Order 已验证的 Scanner、Publisher、Configuration 和启动注册流程，不增加新机制。

- common.gateway：注解、权限枚举、Route 和 Manifest，保持纯 Java 契约。
- gateway-support：Spring / Dubbo 扫描、Nacos JSON 发布、发布批次比较、CAS、有限重试与启动异常收口。
- 各服务 trigger.Application：通过 @Import(GatewayApiConfiguration.class) 显式导入公共配置。
- 各服务 trigger.gateway：本服务名称、发布批次和启动入口。

每个服务只引用本模块，不引用其他服务的扫描/发布实现。注册失败记录日志、不阻止业务服务启动，不发布部分扫描结果；没有后台重试、选主或退出删除。

完整接口目录和运行说明见 ../deploy/nacos/GATEWAY-API.md。
