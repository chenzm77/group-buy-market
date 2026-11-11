# 服务版本与网关契约发布

## 当前阶段

Java 发布端与 Go 网关已经接通版本化协议：各版本分别发布完整契约，自动登记 catalog；网关动态加载多个版本，按服务的显式默认版本处理请求。分流算法和灰度机制的设计留到下一任务，本批没有用户白名单、百分比分流或请求 Header 选版能力。

Java 和 Go 的契约与 catalog 均使用 `schemaVersion: 2`，新网关拒绝 schema 1。独立流量配置当前为 schema 1，这三个 JSON 的格式版本不代表服务版本。现有 Nacos 数据没有被本次代码修改自动迁移。

## 一个版本来源

每个服务在 `trigger.Application.SERVICE_VERSION` 中声明本次发布版本。该服务的 `@DubboService` 与 `*GatewayApiRegistration` 都引用这个常量。版本随程序发布，不放入所有副本共享、可热更新的 Nacos 普通配置。

- 目前 GroupBuy 保持 `2.0.0`，其他服务保持 `1.0.0`，不改变现有内部 RPC 的目标版本。
- 一个服务导出的所有 RPC 接口使用同一个服务版本。扫描器核对真实导出的 Dubbo URL，内部接口也必须通过版本校验。
- 内部 `@DubboReference` 指定的是被调用服务的版本，不引用调用方自己的 `SERVICE_VERSION`。
- 新旧实现需要被分别选中时，必须给出不同的版本，即使它们的接口内容相同。
- 版本格式为三段数字，可带预发布后缀，例如 `1.0.0`、`1.1.0-rc.1`。版本作为精确身份使用，不比较大小，也不自动选择“最新”。

## 每个版本一份完整契约

配置坐标继续使用服务配置里的 Nacos namespace/group；DataId 为：

```text
group-buy-market-user-gateway-api-1.0.0.json
group-buy-market-user-gateway-api-1.1.0.json
```

User 某个版本的契约结构如下，`routes` 在实际发布时包含该版全部对外接口：

```json
{
  "schemaVersion": 2,
  "serviceName": "group-buy-market-user",
  "serviceVersion": "1.0.0",
  "routes": [
    {
      "path": "/api/users/profile",
      "httpMethod": "GET",
      "access": "LOGIN",
      "interfaceName": "com.github.chenzm77.user.api.IUserService",
      "dubboGroup": "",
      "dubboVersion": "1.0.0",
      "methodName": "getProfile",
      "parameterTypes": []
    }
  ]
}
```

`serviceVersion` 必须与每条路由的 `dubboVersion` 相同，`schemaVersion` 仅表示 JSON 格式。旧 `releaseRevision` 已从 Java 模型删除。

同一个服务版本的契约不可变：同内容重复发布幂等成功，不同内容拒绝覆盖。新增版本写入另一个 DataId，旧版本继续保留。同一版本不能靠改变发布顺序覆盖别人。

Inventory、GroupBuy 没有对外 HTTP 接口，仍然发布有真实版本、`routes: []` 的完整契约。这是有效发布，不是初始化占位。接口注解范围仍是现有 46 条对外路由；不在清单里复制 DTO 的字段定义或实例地址。

## catalog 自动登记

固定入口仍为 `group-buy-market-gateway-catalog.json`：

```json
{
  "schemaVersion": 2,
  "dataIds": [
    "group-buy-market-user-gateway-api-1.0.0.json",
    "group-buy-market-user-gateway-api-1.1.0.json"
  ]
}
```

目录只记录已发布的版本契约。它不记录实例在线状态、默认版本、灰度比例，也不会因为新版本登记就自动给它流量。

启动发布顺序：

1. 在本服务的 `ApplicationReadyEvent` 扫描全部 Dubbo 导出信息，校验版本和接口签名。
2. 创建本版本契约；已存在时比较完整内容，同内容成功，不同内容报错。
3. 读取 catalog，合并自己的 DataId，排序后 CAS 提交；冲突后重新读取、重新合并。
4. 契约和目录登记都成功后才记录 `gateway API catalog ready`。

多个副本重复启动不会增加重复目录项。多个服务同时登记不会用旧目录覆盖别人的新条目。契约已发布但目录登记失败时保留契约；下一次发布仍会补登记目录。每个阶段默认最多尝试 16 次，基础间隔 200 毫秒并加入少量随机抖动，避免十二个服务同时启动时持续争抢目录；耗尽后记录失败；修复后重启服务重新登记，不含持续后台恢复任务。

实例退出不删除契约或目录项。版本退役要等流量规则不再引用它，再协调清理；只在目录中删除一个仍会重启的版本，服务下次启动会再次登记。版本生命周期管理不属于本批实现。

## 首次创建的并发语义

不再为每个服务版本预建版本 0 占位。初始化模板提供 schema 2 的空 catalog 和 schema 1 的空流量配置；catalog 缺失时发布器也可并发安全地创建它。流量配置由网关使用者维护，业务服务不写它。

发布器使用非空且不可能等于 MD5 的 `__create_only__` 作为首次创建的 CAS 条件。Nacos 2.5.1 的存储实现具有以下行为：

- 配置不存在：尝试 INSERT，由 `(data_id, group_id, tenant_id)` 唯一键决定唯一赢家。
- 配置已存在：执行带 MD5 条件的 UPDATE，该哨兵值永不匹配，因此不会覆盖。
- 并发 INSERT 冲突或响应丢失：重新读取，判断是同一契约还是冲突契约。
- 即使接口返回成功，也必须读回确认契约一致或自己的目录项存在。真实 embedded 并发测试发现，首次创建竞争可能出现返回成功但实际上由其他请求获胜的情况；只检查返回值会遗漏目录项。
- 修改已有 catalog：使用读取到的原始内容的 MD5，而非重新序列化后的 MD5。

不能用空 MD5 代替此条件；空值可能退化为普通覆盖发布。该创建方式依赖 Nacos 2.5.1 实现，升级服务端时需要重新运行真实 Nacos 验证。客户端升级本身不等于服务端行为已经验证。

源码依据：[ExternalConfigInfoPersistServiceImpl](https://github.com/alibaba/nacos/blob/2.5.1/config/src/main/java/com/alibaba/nacos/config/server/service/repository/extrnal/ExternalConfigInfoPersistServiceImpl.java)、[EmbeddedConfigInfoPersistServiceImpl](https://github.com/alibaba/nacos/blob/2.5.1/config/src/main/java/com/alibaba/nacos/config/server/service/repository/embedded/EmbeddedConfigInfoPersistServiceImpl.java)。

## 默认版本配置与请求流程

`group-buy-market-gateway-traffic.json` 与发现目录分别维护，当前只指定每个服务的默认版本：

```json
{
  "schemaVersion": 1,
  "services": {
    "group-buy-market-user": {
      "defaultVersion": "1.0.0"
    },
    "group-buy-market-auth": {
      "defaultVersion": "1.0.0"
    }
  }
}
```

以上示例只启用 User 和 Auth；其余需要对外提供接口的服务也要逐个加入 `services`。当前 GroupBuy 为 `2.0.0`，其余十一服务为 `1.0.0`；Inventory 和 GroupBuy 没有对外 HTTP 接口，无需设置默认版本。版本是精确身份，不比较大小，也不自动选择目录中的唯一版本或最高版本。

全新环境的两份配置分别是 `dataIds: []` 和 `services: {}`，允许网关先于业务服务启动。服务启动登记后，网关能加载它的契约，但还不会启用 HTTP 接口；待需要启用的版本登记完成，再填写默认版本。没有默认版本的服务、选中版本没有的接口、未知路径或方法均返回空 **404**。

```text
HTTP 方法 + 路径
  → 跨版本的路径归属表：找到服务
  → 该服务的 defaultVersion：选择版本
  → 该版本独立路由表：找到完整契约
  → 按该契约鉴权、转换参数、限流、调用指定 Dubbo version
```

- 同一服务的不同版本可以声明同一路径，并使用不同的权限、RPC 接口、方法和 DTO 类型；不同服务不能占用相同的 HTTP 方法 + 路径，包括尚未启用的版本。
- 选中版本后缺接口直接 404，不跨版本寻找接口。没有可用 Dubbo 实例时按原有 RPC 错误映射失败，不改选另一个服务版本。
- `Watcher` 同时监听 catalog、流量配置及 catalog 中所有版本的契约；先监听再补读，变更通知只触发重新读取，不直接修改生效数据。
- 全部契约与默认版本引用校验通过后，路径归属、版本路由、默认选择一起形成新快照并原子替换。一个请求只获取一次快照，后续阶段沿用该次查出的契约，进行中的请求不随配置变更改版。
- 新默认版本尚未登记、契约缺失/非法、同版本内容被修改、跨服务路径冲突等情况都会拒绝整次更新。运行中保留旧快照并每 5 秒重试；首次启动没有旧快照可保留，此类错误会停止启动。
- 契约不可变检测针对当前已加载的同一 DataId；网关不是历史契约档案，永久的发布约束仍由 Java 发布器和配置维护流程保障。
- 更新默认版本即可全量切换或回切，不覆盖契约；切换不撤销已产生的业务数据。先把默认版本切走或从 `services` 移除该服务，再从 catalog 移除退役版本，否则更新被拒绝。订阅在新快照生效后才移除。
- 请求日志和 Trace 记录选中的服务、版本；普通 HTTP 指标仍只使用原有路径等维度。

专用 Auth Cookie、支付宝通知和业务限流适配仍按 RPC 接口名 + 方法名绑定，沿用这些接口已有的 HTTP 语义。普通路由可以独立改变 DTO；若某一版本改变了上述专用接口的凭证、响应字段或媒体格式，还需显式适配该版本的 HTTP 处理，单靠路由 JSON 不会自动生成这种转换。

灰度配置结构、身份分流规则和算法尚未设计或实现，当前解析器拒绝 `canary` 等未支持字段。

## 分阶段验证与切换

本批包含模型、并发发布、失败恢复、十二个 Spring 注册入口及真实 Dubbo TCP 泛化调用的测试。另在临时启动的官方 Nacos 2.5.1（embedded 存储）上验证首次创建、十二版本并发登记和同版本契约冲突。外部 MySQL 存储分支已核对源码，尚未实测。真实 Dubbo 测试通过直连隔离验证 version，不代表已经完成 Java/Nacos/Dubbo-go 的服务发现联调。

Go 测试覆盖 schema 2 校验、版本共存、默认切换与回切、版本独立接口、动态订阅增删、失败保留旧表和恢复、并发请求快照一致性。HTTP 集成测试用真实 Watcher/Store 验证切换后权限与 DTO 契约改变、在途请求继续使用旧版，以及缺失接口不回退；配置源和 RPC 对端使用内存替身。完整 Java/Nacos/Dubbo-go 双版本部署联调仍待完成。下一任务再设计灰度机制和分流算法。

旧 Nacos catalog 是 schema 1 时，发布器拒绝覆盖它；初始化脚本也会跳过已有配置。正式切换应在新版网关就绪后，备份旧目录、明确迁移为空的 schema 2 目录，再启动对应版本服务完成登记，并配置默认版本。不能只运行旧初始化脚本就认为已有环境完成迁移。

### 可复现的真实 Nacos 验证

准备独立 Nacos 2.5.1 测试实例后，显式运行：

```bash
mvn -pl group-buy-market-gateway-support -am \
  -Dtest=NacosGatewayApiPublisherIT -Dsurefire.failIfNoSpecifiedTests=false \
  -Dgateway.test.nacos=127.0.0.1:18848 test
```

该测试使用随机 Group，只清理本次创建的配置，不启动或修改业务服务。普通单元测试不会自动连接 Nacos。
