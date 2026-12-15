# 服务发布号与 RPC 契约共存约定

## Auth 调 User

Auth 和 User 的初始发布号都是 `1.0.0`。假设 User 改了一条 SQL，准备放量 `1.1.0`。Auth 关心两件事，一是它手里的接口能否继续调用，二是这次请求该去哪个版本。这两件事可以独立决定。

| | User 当前版本 | 假设的兼容新版 |
|---|---|---|
| 服务发布号、Dubbo 导出版本 | `1.0.0` | `1.1.0` |
| 网关路由清单 | `group-buy-market-user-gateway-api-1.0.0.json` | `group-buy-market-user-gateway-api-1.1.0.json` |
| Java API 制品 | `group-buy-market-user-api:1.0.0` | 同一份制品 |
| Dubbo 接口全名 | `com.github.chenzm77.user.api.IUserService` | 同一个接口 |

十二个服务的 API 都使用固定的 artifactId，例如 `group-buy-market-user-api`。接口和 DTO 的 Java 包名也保持稳定。API POM 的 `<version>` 表示这份 Java 契约的版本。

服务发版时，更新服务父 POM、实现模块的父版本、启动类的 `SERVICE_VERSION` 和部署中的 OTel 版本。服务启动后仍按发布号上报一份完整路由。API 模块在自己的 POM 中声明版本，由根 POM 单独聚合，服务和调用方分别固定所需的 API 版本。只改实现时可以单独发布服务。修改 API 模块中的接口、DTO 或路由注解时才发布新的 API 制品。

## 一次调用怎么选版

Auth 在 `RpcClientConfiguration` 中只装配一次 `IUserService.class`、目标服务名和缺省版本 `1.0.0`。调用方使用一份 `UserServiceProfileProvider` 做 DTO 转换。它在发起调用时取一次强类型代理，创建用户遇到异常时，补查也走刚才选中的版本。[Auth 调用方装配](group-buy-market-auth/group-buy-market-auth-infrastructure/src/main/java/com/github/chenzm77/auth/infrastructure/adapter/acl/RpcClientConfiguration.java)

沿用已有 Nacos traffic。例如只给用户 42 放量，只配置 User 时，完整示例如下。已有其他条目时一并保留。

```json
{
  "schemaVersion": 2,
  "services": {
    "group-buy-market-user": {
      "defaultVersion": "1.0.0",
      "canary": { "version": "1.1.0", "userIds": ["42"], "percentage": 0 }
    }
  }
}
```

1. 先部署兼容的 User 新版，保留旧实例。Dubbo 使用相同接口全名、不同导出版本区分它们。
2. 更新 traffic。Auth 根据入站 Dubbo 附件中的可信用户 ID 选版，无身份请求使用配置的默认版。整项 User 规则缺省时使用 Auth 装配的基线。
3. `rpc-support` 用接口类型和选中的精确版本创建 Dubbo 引用，沿用当前应用的注册中心配置。相同目标的后续调用复用引用，调用方只缓存 Supplier，每次调用取当前代理。版本退出服务规则并连续闲置至少 5 分钟后可回收，重新启用时按需重建。未配置服务规则时保留基线版本。目标不可用时该次调用失败。
4. 删除 `canary` 可撤回灰度。需要全量切换时将 `defaultVersion` 改为新版。以上规则变更都可以在同一个运行中的 Auth 进程内生效。[动态引用](group-buy-market-rpc-support/src/main/java/com/github/chenzm77/rpc/traffic/VersionedDubboReferences.java)

## 契约变了，上游怎么办

| User 的变化 | Auth 如何接入 |
|---|---|
| 只改查询实现，原接口行为兼容 | 继续使用现有 API 包。部署 User 后更新 traffic，运行中的 Auth 即可切换。 |
| API 包新增方法，Auth 继续调用原方法 | User 可以发布新 API 制品。已有方法仍兼容时，Auth 可以继续依赖旧制品。 |
| Auth 需要新增的方法或新的 DTO | Auth 更新同一 artifactId 的 Maven 依赖版本，调整防腐层并发版。调用新增能力前，确保它可能选中的 User 部署都支持该能力。 |
| User 删除或改变了 Auth 仍在使用的方法 | 先让 User 同时支持旧调用，再迁移 Auth，最后下线旧契约。如果两套契约必须直接切换，需要分别部署相匹配的上下游并隔离其流量。 |

每个上游实例对同一个下游只依赖一份 Java API。修改 traffic 会影响所有使用这份服务规则的调用方，切换前要确认仍在运行的消费者可以调用目标版本。`bind` 的缺省版本只在 traffic 没有该服务规则时生效。项目当前的内部路由按目标服务选版，成对隔离不同代的上下游需要单独安排。

## 内部 RPC 的接入范围

有出站 RPC 的服务通过各自的 `RpcClientConfiguration` 装配下游引用。User 在提交账户封禁后调用 Auth，接收该调用的 Auth 版本需提供 `recordAccountBan`。订单调拼团、库存和营销时仍保留 3 秒超时和 1 次重试。商品详情查营销券时使用 1 秒超时和 0 次重试。配置作用于这个调用方引用的每一个兼容发布版本。[订单出站装配](group-buy-market-order/group-buy-market-order-infrastructure/src/main/java/com/github/chenzm77/order/infrastructure/adapter/acl/RpcClientConfiguration.java) · [商品出站装配](group-buy-market-goods/group-buy-market-goods-infrastructure/src/main/java/com/github/chenzm77/goods/infrastructure/adapter/acl/RpcClientConfiguration.java)

Java 内部 RPC 使用 traffic 的 `services` 部分。网关独立处理 `routeOverrides` 中按 HTTP 方法和路径配置的入口规则。仓库里的内部 RPC 以所选服务发布号作为 Dubbo 引用版本，因此供这些调用方使用的接口要按相应发布号导出。网关发起泛化调用时则直接读取该条路由的 `dubboVersion`。

## Dubbo 单响应接口与异步执行

**Java API 可以声明业务返回类型 `T` 或 `CompletableFuture<T>`。** 前者允许两端分别选择异步，后者直接给 Java 调用方提供可组合的 Future。

1. **声明 `T`。** 服务端可以通过 `AsyncContext` 延迟回包，调用方也可以通过 Dubbo 的 `asyncCall(...)` 并行发起查询。商品详情调用库存、拼团和营销时仍用这种调用方式。 [Goods 商品详情编排](/Users/zhemengchen/group-buy-market/group-buy-market-goods/group-buy-market-goods-app/src/main/java/com/github/chenzm77/goods/app/service/GoodsApplicationService.java:98)
2. **声明 `CompletableFuture<T>`。** Goods 商品详情直接返回应用层 Future，由 Dubbo 在完成后返回结果。Order 在防腐层用 `join()` 等待 DTO，Go 网关继续同步泛化调用。已发布方法从 `T` 切换到 `CompletableFuture<T>` 时，Java 强类型调用方需要适配。 [Goods RPC 入口](/Users/zhemengchen/group-buy-market/group-buy-market-goods/group-buy-market-goods-trigger/src/main/java/com/github/chenzm77/goods/trigger/rpc/GoodsServiceRpc.java:24)

评估异步化收益时，要看原线程是否能在 I/O 等待期间交还，以及独立查询是否能重叠。同步工作全部完成后再包装成 Future，原线程仍承担此前的执行时间。 [Dubbo 异步调用](https://dubbo.apache.org/en/overview/mannual/java-sdk/tasks/framework/async/)
