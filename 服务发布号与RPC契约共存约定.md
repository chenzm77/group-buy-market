# 服务发布号与 RPC 契约共存约定

每次发版都以服务发布号发布一份完整的路由清单。网关按服务发布号选清单，再按具体路由记录的接口版本发起 Dubbo 调用。Dubbo 接口版本可以独立管理。

仓库里的 Java 服务同时按发布号发布 API JAR，并沿用发布号作为 Dubbo 接口版本。即使只修了一个 bug，两个版本的 DTO 字段完全一样，调用方也能在同一个进程里分别使用两版的接口和 DTO。

## 一个发布号怎么落到项目里

以 Auth 为例。第一列是仓库当前版本，第二列是假设将来发布的补丁版。

| 项目 | Auth `1.0.0` | Auth `1.0.1` |
|---|---|---|
| Maven 坐标（groupId 均为 `com.github.chenzm77`） | `group-buy-market-auth-api-v1.0.0:1.0.0` | `group-buy-market-auth-api-v1.0.1:1.0.1` |
| Java 接口 | `com.github.chenzm77.auth.api.v1_0_0.IAuthService` | `com.github.chenzm77.auth.api.v1_0_1.IAuthService` |
| 登录入参（相对于各自接口所在包） | `dto.PhoneCodeAuthRequestDTO` | `dto.PhoneCodeAuthRequestDTO` |
| Dubbo 导出与引用的 version | `1.0.0` | `1.0.1` |
| Nacos 路由清单 DataId | `group-buy-market-auth-gateway-api-1.0.0.json` | `group-buy-market-auth-gateway-api-1.0.1.json` |

**完整版本为什么在 Maven 坐标里写两次？** `artifactId` 带上发布号，让 Maven 可以把两个 JAR 同时放进调用方的 classpath。`version` 记录该制品的实际发布号。Java 类型另靠全限定名区分，所以接口和所属 DTO 一起进入版本包。Java 包名以 `v` 开头，发布号中的点写成一个下划线，连字符写成两个下划线。例如 `1.0.1-rc.1` 对应 `v1_0_1__rc_1`。

仓库目录仍叫 `group-buy-market-auth-api/`，它是存放当前源码的固定位置。发布出去的名字由模块 POM 的 `artifactId` 决定。契约测试按服务父 POM 的发布号核对 API 制品名与 Java 包名，并单独核对扫描到的 Dubbo 接口版本。[Auth API 模块](group-buy-market-auth/group-buy-market-auth-api/pom.xml) · [Auth 接口与 DTO](group-buy-market-auth/group-buy-market-auth-api/src/main/java/com/github/chenzm77/auth/api/v1_0_0/)

## 一个上游怎么同时调两版

假设一个上游要给 Auth 登录做灰度，它在自己的 POM 中同时依赖表里的两个坐标，再声明两个强类型引用。

```java
@DubboReference(version = com.github.chenzm77.auth.api.v1_0_0.IAuthService.VERSION)
private com.github.chenzm77.auth.api.v1_0_0.IAuthService stableAuth;

@DubboReference(version = com.github.chenzm77.auth.api.v1_0_1.IAuthService.VERSION)
private com.github.chenzm77.auth.api.v1_0_1.IAuthService canaryAuth;
```

灰度命中时，构造 `v1_0_1.dto.PhoneCodeAuthRequestDTO` 交给 `canaryAuth.login(...)`。其余请求使用 `v1_0_0` 的 DTO 和 `stableAuth`。两个 DTO 即使字段相同，也是不同的 Java 类型，传错会在编译时被发现。完成切换后，上游可以一起移除旧引用和旧依赖。只调用一个版本的服务始终只需引入那一版。

网关在入口选中服务版本后，直接使用该版路由清单里的接口全名、参数全名和 Dubbo 版本发起泛化调用。内部 RPC 的调用方按同一份 traffic 中的 `services` 规则选择自己登记的强类型引用。当前 12 个服务均为 `1.0.0`，上面的 `1.0.1` 仅用于演示新契约的接入方式。

## 订单如何决定调用哪一版拼团

订单只需运行一个版本。它的 `RpcClientConfiguration` 为 `GroupBuyProvider` 建立“拼团发布号 → 该版防腐层实现”的表。领域和应用层照常调用 `tryReserveGroupSeat`。每次调用先执行 `target.current()`，选中的适配器负责构造自己版本的 DTO 并调用自己的 `@DubboReference`。[订单出站 RPC 装配](group-buy-market-order/group-buy-market-order-infrastructure/src/main/java/com/github/chenzm77/order/infrastructure/adapter/acl/RpcClientConfiguration.java)

例如给拼团发布 `1.0.1`，只让用户 42 试用，可以按以下顺序操作。

1. 发布拼团新版的 API 和服务实例，保留旧版。服务自动登记当版的路由清单，纯内部服务也可以登记空清单。
2. 订单、商品等调用拼团的服务分别引入新版 API，增加一个实现各自领域端口的新版适配器。在该端口的 `router.bind` 中并列登记两版适配器，发布这些调用方。此时已有流量继续走旧版。
3. 在现有 `group-buy-market-gateway-traffic.json` 的 `services` 中新增或更新拼团这一项。如果已配置其他服务，保留原有条目。只配置拼团时，完整文件如下。

```json
{
  "schemaVersion": 2,
  "services": {
    "group-buy-market-groupbuy": {
      "defaultVersion": "1.0.0",
      "canary": { "version": "1.0.1", "userIds": ["42"], "percentage": 0 }
    }
  }
}
```

4. 配置到达订单实例后，用户 42 的订单调用新版拼团，其他用户、匿名请求和无用户身份的后台任务调用默认版。调用库存时独立使用库存自己的规则。删除拼团的 `canary` 即可撤回，切换只影响随后发起的调用。
5. 全量提升时，把 `defaultVersion` 设为新版并删除 `canary`。待调用方都已切换、在途调用结束后再下线旧版，后续发版同步更新本地基线并清理旧引用。

有出站 RPC 的服务各自订阅一次 traffic。每份新配置先校验格式，再检查本实例调用的每个下游是否备齐默认版和灰度版适配器，校验通过才整体替换内存规则。启动时需要能读到有效的配置文件，初始化模板 `{"schemaVersion":2,"services":{}}` 即可。运行中收到无效配置会记录原因并继续用旧规则。各实例独立收到变更，发布期间可能短暂使用不同快照。

规则按网关已验证、经 Dubbo 传递的 `x-gbm-user-id` 分桶，算法和 Go 网关一致。商品详情的异步读在发起 RPC 时选版，完成回调只处理结果。PUBLIC 接口沿用现有身份策略。服务在 traffic 中没有条目时，内部 RPC 使用调用方登记的本地基线，网关只开放被 `routeOverrides` 显式选中的入口。MQ 消费和定时任务没有入站用户身份时发起的 RPC 使用默认版。[公共选版组件](group-buy-market-rpc-support/src/main/java/com/github/chenzm77/rpc/traffic/RpcTrafficRouter.java)

## 下次发版改哪里

1. 提供方更新服务父 POM 的项目版本和各子模块的父版本引用。更新 API 的 `artifactId`、本服务内对该制品的依赖，以及接口上的 `VERSION`。将接口和 DTO 移到新版本包，更新本服务的导入。
2. 从该版源码构建服务与 API，将新坐标及所需父 POM 发布到制品仓库，保留已发布的旧坐标。同步更新本版部署的 OTel `service.version`。服务启动时沿用现有机制，用实际导出的接口发布本版路由并登记 catalog。
3. 需要接入新版的调用方显式添加新 API 坐标。灰度期间保留仍在使用的旧坐标、对应引用和可用的旧实例。入口和内部 RPC 的放量比例都由 Nacos traffic 控制。
4. 更新网关契约测试模块对当前 API 的测试依赖与用例，运行 `mvn clean verify`。共享路由样例有变化时，也在 `group-buy-market-gateway/` 运行 `go test ./...`。[网关契约测试](group-buy-market-gateway-support/src/test/java/com/github/chenzm77/gateway/GatewayApiContractTest.java) · [路由发布细节](deploy/nacos/GATEWAY-API.md)
