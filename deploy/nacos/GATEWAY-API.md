# 服务版本与网关契约发布

## 当前阶段

本批完成版本约定、十二个服务的版本接入、按版本发布完整契约、自动登记 catalog（改造步骤 1—4）。Go 网关仍使用旧协议；多版本加载和灰度决策属于下一批。这批是供代码审查的中间阶段，不能把新 Java 发布端和旧 Go 网关作为完整组合上线。

Java 的契约与 catalog 均升级为 `schemaVersion: 2`。旧网关明确拒绝该格式，不会把多版本配置误当成单版本路由。现有 Nacos 数据没有被本次代码修改自动迁移。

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

不再为每个服务版本预建版本 0 占位。初始化模板只有一份 schema 2 的空 catalog；catalog 缺失时发布器也可并发安全地创建它。

发布器使用非空且不可能等于 MD5 的 `__create_only__` 作为首次创建的 CAS 条件。Nacos 2.5.1 的存储实现具有以下行为：

- 配置不存在：尝试 INSERT，由 `(data_id, group_id, tenant_id)` 唯一键决定唯一赢家。
- 配置已存在：执行带 MD5 条件的 UPDATE，该哨兵值永不匹配，因此不会覆盖。
- 并发 INSERT 冲突或响应丢失：重新读取，判断是同一契约还是冲突契约。
- 即使接口返回成功，也必须读回确认契约一致或自己的目录项存在。真实 embedded 并发测试发现，首次创建竞争可能出现返回成功但实际上由其他请求获胜的情况；只检查返回值会遗漏目录项。
- 修改已有 catalog：使用读取到的原始内容的 MD5，而非重新序列化后的 MD5。

不能用空 MD5 代替此条件；空值可能退化为普通覆盖发布。该创建方式依赖 Nacos 2.5.1 实现，升级服务端时需要重新运行真实 Nacos 验证。客户端升级本身不等于服务端行为已经验证。

源码依据：[ExternalConfigInfoPersistServiceImpl](https://github.com/alibaba/nacos/blob/2.5.1/config/src/main/java/com/alibaba/nacos/config/server/service/repository/extrnal/ExternalConfigInfoPersistServiceImpl.java)、[EmbeddedConfigInfoPersistServiceImpl](https://github.com/alibaba/nacos/blob/2.5.1/config/src/main/java/com/alibaba/nacos/config/server/service/repository/embedded/EmbeddedConfigInfoPersistServiceImpl.java)。

## 灰度配置约定（下一批实现）

建议单独使用 `group-buy-market-gateway-traffic.json`，与发现目录分别维护：

```json
{
  "schemaVersion": 1,
  "services": {
    "group-buy-market-user": {
      "defaultVersion": "1.0.0",
      "canary": {
        "version": "1.1.0",
        "userIds": ["10001"],
        "percentage": 5
      }
    }
  }
}
```

以上是下一批的配置设计，本批没有创建该运行期配置，也没有在 Java 或 Go 中实现规则模型。

- 每个服务明确指定默认版本；缺少规则时不猜测最高版本。
- 指定可信登录用户优先进入 canary，其余登录用户按服务名和用户 ID 稳定分桶。匿名用户进入默认版本。
- `percentage` 为 0—100 的用户比例，不承诺精确的请求比例；用户 ID 用字符串，避免编辑器的整数精度问题。
- 当前设计一个默认版本加一个 canary 版本；目录中可以保留更多已发布版本。
- 所引用的契约全部加载、校验成功后，策略和契约一起形成新的不可变快照。
- 选中版本后，使用该版完整契约；缺接口或缺实例时明确失败，不借用其他版本。
- 回切只改变规则指向，不覆盖版本契约，不撤销已经产生的业务数据。

## 分阶段验证与切换

本批包含模型、并发发布、失败恢复、十二个 Spring 注册入口及真实 Dubbo TCP 泛化调用的测试。另在临时启动的官方 Nacos 2.5.1（embedded 存储）上验证首次创建、十二版本并发登记和同版本契约冲突。外部 MySQL 存储分支已核对源码，尚未实测。真实 Dubbo 测试通过直连隔离验证 version，不代表已经完成 Java/Nacos/Dubbo-go 的服务发现联调。

下一批需要让 Go 网关接入 schema 2 的目录与契约、按服务版本保存路由，以及读取独立的流量规则。随后用两个真实 User 发布版本演练灰度、全量和回切。

旧 Nacos catalog 是 schema 1 时，发布器拒绝覆盖它；初始化脚本也会跳过已有配置。正式切换应在新版网关就绪后，备份旧目录、明确迁移为空的 schema 2 目录，再启动对应版本服务完成登记，并配置默认版本。不能只运行旧初始化脚本就认为已有环境完成迁移。

### 可复现的真实 Nacos 验证

准备独立 Nacos 2.5.1 测试实例后，显式运行：

```bash
mvn -pl group-buy-market-gateway-support -am \
  -Dtest=NacosGatewayApiPublisherIT -Dsurefire.failIfNoSpecifiedTests=false \
  -Dgateway.test.nacos=127.0.0.1:18848 test
```

该测试使用随机 Group，只清理本次创建的配置，不启动或修改业务服务。普通单元测试不会自动连接 Nacos。
