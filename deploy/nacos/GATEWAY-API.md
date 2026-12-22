# 服务版本与网关契约发布

## 当前阶段

Java 发布端与 Go 网关已经接通版本化协议：各版本分别发布完整契约，自动登记 catalog；网关动态加载多个版本，支持默认版本、指定用户灰度和稳定比例灰度。规则仍由维护者在 Nacos 的 traffic 中调整；按可信 Session 中的用户身份选版，不接受请求 Header 自报版本或用户身份。

Java 发布端和 Go 网关都使用 schema 3 服务清单。Catalog 使用 schema 2，Traffic 使用 schema 2。服务本身的版本由 `serviceVersion` 标识。

## 服务发布号

每次发布服务都以该服务的发布号发布一份完整路由清单，清单的 `serviceVersion` 和 DataId 中的版本必须一致。仓库中的 Java 服务用父 POM 的 `<version>` 声明发布号，实现模块继承它。`Application.SERVICE_VERSION` 用于清单发布，当前服务也沿用同一个值作为 Dubbo 接口版本。各服务的 API 制品版本和出站调用约定见[服务发布号与 RPC 契约共存约定](../../服务发布号与RPC契约共存约定.md)。

- 当前 12 个业务服务的初始发布号统一为 `1.0.0`。
- Dubbo 接口版本可以独立演进，同一应用的不同接口可以使用各自的版本。扫描器从实际导出的 Dubbo URL 读取每条路由的接口版本。
- 十二个服务的 Java API 制品都独立发版。服务和调用方各自在父 POM 中固定所需的 API 版本，例如订单依赖 `group-buy-market-groupbuy-api:1.0.0`。只改服务实现时可复用现有 API 制品。
- 服务发版时更新服务父 POM、实现模块的父版本、启动类的 `SERVICE_VERSION` 和部署中的 OTel 版本。API 模块通过自己的 `<version>` 标识 Java 契约，artifactId、接口和 DTO 的包名保持稳定。
- 内部 Java 调用方按 traffic 选服务发布号，由 rpc-support 为同一份接口创建并复用对应 Dubbo 版本的引用。仓库中的服务按发布号导出供此机制调用的接口。
- 新旧部署需要各自接收灰度流量时，每条 route 的 Dubbo 接口全名、group 和版本组合必须能定位到目标部署。例如两版都使用同一个接口全名和 group 时，可以用不同的 Dubbo 接口版本区分提供者。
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
  "schemaVersion": 3,
  "serviceName": "group-buy-market-user",
  "serviceVersion": "1.1.0",
  "routes": [
    {
      "path": "/api/users/profile",
      "httpMethod": "GET",
      "access": "LOGIN",
      "backend": {
        "type": "dubbo",
        "dubbo": {
          "interfaceName": "com.github.chenzm77.user.api.IUserService",
          "dubboGroup": "",
          "dubboVersion": "1.1.0",
          "methodName": "getProfile",
          "parameterTypes": [],
          "timeoutMs": 0
        }
      },
      "behavior": {
        "requestAdapter": "single-dto.v1",
        "responseAdapter": "json.v1",
        "errorAdapter": "json-error.v1",
        "afterAuthorize": [],
        "beforeInvoke": [],
        "response": []
      }
    }
  ]
}
```

`@GatewayApi.timeoutMs` 写入 `backend.dubbo.timeoutMs`。省略或 0 继承网关默认 RPC 超时，正数范围为 1 至 300000 毫秒。订单创建使用 10000 毫秒，仍服从父请求的更短期限。超时不能证明服务端没有提交，客户端重试下单须复用原 requestId。

路由顶层的 `access` 指定通用鉴权策略。鉴权通过后先执行 `afterAuthorize`，当前所有业务路由均将它留空。调用前插件优先放在 `beforeInvoke`，Dubbo 在解析参数后执行，HTTP 在转发前执行。每个插件只注册在一个阶段。

`serviceVersion` 用于按服务发布号选清单。`backend.dubbo.dubboVersion` 用于创建 Dubbo 引用，可以和发布号取不同的值。`schemaVersion` 表示 JSON 格式版本。

新增 `timeoutMs` 时先更新网关读取端，再更新服务发布端。如果环境中已经登记了旧版 Order 清单，调整下单超时也属于契约变化，须按新服务版本发布。

同一个服务版本的契约不可变：同内容重复发布幂等成功，不同内容拒绝覆盖。新增版本写入另一个 DataId，旧版本继续保留。同一版本不能靠改变发布顺序覆盖别人。

GroupBuy 发布有真实版本、`routes: []` 的完整契约。Inventory 发布管理员路由 `PUT /api/admin/inventory/stock`，单 DTO 传入 `skuId` 和 `totalStock`。设置的总量包含可用、锁定和已售库存。具体路由以服务扫描生成的清单为准。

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

1. 在本服务的 `ApplicationReadyEvent` 扫描 Dubbo 导出信息，读取实际调用坐标，校验路由的接口签名。
2. 创建本版本契约；已存在时比较完整内容，同内容成功，不同内容报错。
3. 读取 catalog，合并自己的 DataId，排序后 CAS 提交；冲突后重新读取、重新合并。
4. 契约和目录登记都成功后才记录 `gateway API catalog ready`。

多个副本重复启动不会增加重复目录项。多个服务同时登记不会用旧目录覆盖别人的新条目。契约已发布但目录登记失败时保留契约；下一次发布仍会补登记目录。每个阶段默认最多尝试 16 次，基础间隔 200 毫秒并加入少量随机抖动，避免十二个服务同时启动时持续争抢目录；短重试耗尽或客户端初始化遇到 Nacos 通信故障时，后台用同一份清单重试。间隔从 5 秒起逐次翻倍，最大 300 秒。扫描失败、同版本冲突和非法目录标为 REJECTED，需修复。可通过 `GatewayApiRegistration.status()` 区分 PENDING、RETRYING、PUBLISHED、REJECTED。

实例退出不删除契约或目录项。版本退役要等流量规则不再引用它，再协调清理；只在目录中删除一个仍会重启的版本，服务下次启动会再次登记。版本生命周期管理不属于本批实现。

## 首次创建的并发语义

不再为每个服务版本预建版本 0 占位。初始化模板提供 schema 2 的空 catalog 和 schema 2 的空流量配置；catalog 缺失时发布器也可并发安全地创建它。流量配置由网关使用者维护，业务服务不写它。

发布器使用非空且不可能等于 MD5 的 `__create_only__` 作为首次创建的 CAS 条件。Nacos 2.5.1 的存储实现具有以下行为：

- 配置不存在：尝试 INSERT，由 `(data_id, group_id, tenant_id)` 唯一键决定唯一赢家。
- 配置已存在：执行带 MD5 条件的 UPDATE，该哨兵值永不匹配，因此不会覆盖。
- 并发 INSERT 冲突或响应丢失：重新读取，判断是同一契约还是冲突契约。
- 即使接口返回成功，也必须读回确认契约一致或自己的目录项存在。真实 embedded 并发测试发现，首次创建竞争可能出现返回成功但实际上由其他请求获胜的情况；只检查返回值会遗漏目录项。
- 修改已有 catalog：使用读取到的原始内容的 MD5，而非重新序列化后的 MD5。

不能用空 MD5 代替此条件；空值可能退化为普通覆盖发布。该创建方式依赖 Nacos 2.5.1 实现，升级服务端时需要重新运行真实 Nacos 验证。客户端升级本身不等于服务端行为已经验证。

源码依据：[ExternalConfigInfoPersistServiceImpl](https://github.com/alibaba/nacos/blob/2.5.1/config/src/main/java/com/alibaba/nacos/config/server/service/repository/extrnal/ExternalConfigInfoPersistServiceImpl.java)、[EmbeddedConfigInfoPersistServiceImpl](https://github.com/alibaba/nacos/blob/2.5.1/config/src/main/java/com/alibaba/nacos/config/server/service/repository/embedded/EmbeddedConfigInfoPersistServiceImpl.java)。

## 默认版本、灰度配置与请求流程

`group-buy-market-gateway-traffic.json` 与发现目录分别维护，指定每个服务的默认版本和可选灰度规则。以下示例假设 User 的两个版本均已发布并登记：

```json
{
  "schemaVersion": 2,
  "services": {
    "group-buy-market-user": {
      "defaultVersion": "1.0.0",
      "canary": {
        "version": "1.1.0",
        "userIds": ["10001", "10002"],
        "percentage": 5
      }
    },
    "group-buy-market-auth": {
      "defaultVersion": "1.0.0"
    }
  }
}
```

以上示例启用 User 和 Auth。启用库存管理时，在 `services` 中为 `group-buy-market-inventory` 指定默认版本，或通过下文的入口规则启用库存管理路由。GroupBuy 的空路由清单仍可用于 Java 内部 RPC 选版。版本是精确身份。

全新环境的两份配置分别是 `dataIds: []` 和 `services: {}`，允许网关先于业务服务启动。服务启动登记后，目录中可以看到该版本，网关暂不读取该清单；待需要启用的版本登记完成，再填写默认版本。未启用的入口、选中版本缺少的接口、未知路径或方法均返回空 **404**。

```text
HTTP 方法 + 路径
  → 查入口索引，固定本次选路规则（VersionSelector）
  → 有 routeOverrides 用入口规则，其余使用唯一启用服务的规则
  → 有生效的用户灰度规则时识别 Session
  → 指定用户优先，再按稳定比例选择目标，其他请求与匿名请求使用默认目标
  → 该版本独立路由表：找到完整契约
  → 按该契约鉴权、运行插件，调用指定 Dubbo 接口或转发到 HTTP 后端
```

- 同一服务的不同版本可以声明同一路径，并使用不同的权限、RPC 接口、方法和 DTO 类型；不同服务也可以登记同一入口。只有 `services` 的默认和灰度版本参与普通入口索引，包括比例为 0 的已配置灰度版本。多个启用服务声明同一入口时，须在 `routeOverrides` 中指明该入口的目标。
- 选中版本后缺接口直接 404，不跨版本寻找接口。没有可用 Dubbo 实例时按原有 RPC 错误映射失败，不改选另一个服务版本。
- `Synchronizer` 同时监听 catalog、流量配置及 流量配置实际引用的服务及入口目标契约；先监听再补读，变更通知只触发重新读取，不直接修改生效数据。
- 目标契约、组件编译与默认/灰度版本引用校验通过后，入口索引、版本路由、流量规则一起形成新快照并原子替换。`Router.Match` 固定同一份入口规则和候选契约，身份查询期间发生配置变更，也继续使用该次匹配的规则和路由；选定后的契约贯穿后续阶段。
- 默认或灰度版本尚未登记、契约缺失/非法、同版本内容被修改、启用的入口有歧义且缺少显式规则等情况都会拒绝整次更新。运行中保留旧快照并每 5 秒重试；首次启动没有旧快照可保留，此类错误会停止启动。
- 停流后保留已见契约用于不可变校验，直至目录退役。历史清单的缺失或内容错误不会阻止无关的发布，重新引流时会再次校验。网关不是历史契约档案，永久的发布约束仍由 Java 发布器和配置维护流程保障。
- 更新默认版本即可全量切换或回切，不覆盖契约；切换不撤销已产生的业务数据。先移除服务规则和入口规则中对退役版本的所有引用，再从 catalog 移除退役版本，否则更新被拒绝。订阅在新快照生效后才移除。
- 请求日志和 Trace 记录选中的服务、版本；普通 HTTP 指标仍只使用原有路径等维度。

Auth Cookie、支付宝通知和限流所需的适配器或插件均由服务在 `behavior` 中声明。各版本可选择不同的已安装适配器和组件；JSON 不能生成新的可执行实现。HTTP 后端可透传普通、流式或 WebSocket 响应，详细字段见 [通用化说明](../../group-buy-market-gateway/REVIEW.md)。

### 一个公网入口从 User 迁到 Address

假设 User 通过 Dubbo 提供 `GET /api/users/addresses`，新拆出的 Address 用 HTTP 提供同一个公网入口。双方按原流程发布各自的完整清单，各自声明鉴权、后端和插件。先保留 User 的服务级配置，单独登记 Address 的清单，此时请求仍走 User。要让用户 42 试用 Address，在同一份 traffic 中写：

```json
{
  "schemaVersion": 2,
  "services": {
    "group-buy-market-user": { "defaultVersion": "1.0.0" }
  },
  "routeOverrides": [
    {
      "httpMethod": "GET",
      "path": "/api/users/addresses",
      "defaultTarget": { "serviceName": "group-buy-market-user", "serviceVersion": "1.0.0" },
      "canary": {
        "target": { "serviceName": "group-buy-market-address", "serviceVersion": "1.1.0" },
        "userIds": ["42"],
        "percentage": 0
      }
    }
  ]
}
```

- 精确匹配方法和路径。用户 42 走 Address，其他人和匿名请求选择 User。最终仍按所选契约鉴权。User 的其他接口沿用服务规则，Address 的其他接口保持未启用。
- 入口目标直接指向某份已登记清单，该清单必须包含同方法、同路径的契约。默认和灰度目标独立校验。入口规则确定目标后直接执行该版契约，服务级灰度不再二次选版。Java 内部 RPC 继续只读取 `services`。
- 要全量切换，把 `defaultTarget` 改为 Address 并删除 `canary`。要回切，把默认目标改回 User。只要启用的服务策略仍然同时声明此入口，就需要保留显式选择；仅剩一个服务声明时，可以删除覆盖，恢复继承。
- 入口比例灰度的分桶键为 HTTP 方法、一个空格和外部路径（例如 `GET /api/users/addresses`），服务级分桶键仍为服务名。目标变动不会改变同一入口的用户分桶。

### 服务级灰度规则的精确含义

- `canary` 可省略，省略表示所有请求使用默认版本。字段出现时，`version`、`userIds`、`percentage` 必须全部提供且非 null；`userIds: []` 和 `percentage: 0` 都有效。`canary: null` 拒绝，关闭灰度请删除该字段。
- 灰度版本必须不同于默认版本，且两者都已登记并完整加载。即使比例为 0、名单为空，也校验灰度版本引用。
- `userIds` 是 Session 中的内部用户 ID，使用无重复、无前导零的正 int64 十进制字符串；不使用公开 UUID，不接受 JSON 数值。名单只影响选版，不授予任何业务权限。
- `percentage` 为 0—100 的整数。指定用户优先进入灰度，其他有效登录用户按服务名和用户 ID 稳定分桶；匿名和 Session 过期使用默认版本。100 表示所有有效登录用户进入灰度，匿名仍用默认版本；实际请求量比例不承诺等于用户分桶比例。
- 分桶协议固定为 `SHA-256(服务名 + NUL 字节 + 用户 ID 的十进制字符串)`，取摘要前 8 字节作为大端无符号整数，对 10000 取模；桶号小于 `percentage * 100` 时命中。各网关实例结果一致，比例单独从 5 扩到 10 时原有用户继续命中；版本号不参与哈希，更换灰度版本也不重排分桶。算法变化会改变用户分组，应作为行为变更处理。
- 名单与比例均为空/0 时，灰度不会触发额外身份识别。没有灰度时保留原来的身份访问流程。
- 有生效的灰度规则时，先从 `sessionId` Cookie 识别用户，随后按选中版本的 `access` 鉴权；通过请求局部的 `requestAuth` 复用结果，一次请求最多读取一次 Session。PUBLIC 路由也可能为了灰度查询身份，但仍不把该身份传给业务 RPC。
- Session 过期可以按匿名处理；Redis 故障、损坏身份数据返回 503，重复或超长凭证 Cookie 返回 400，不以基础设施失败为由悄悄改选默认版本。此阶段出错尚无法选定版本，按默认契约的错误响应适配返回；默认版没有该路径时使用通用 JSON 错误，不调用任何 RPC。
- 按用户选版的响应携带 `Vary: Cookie` 和 `Cache-Control: no-store`（普通响应还带 private），包括选中版本缺接口产生的 404，避免共享缓存混用不同用户的版本响应。

| 操作 | traffic 的修改 |
|---|---|
| 指定人员验证 | 配置名单，percentage 设为 0 |
| 扩大范围 | 增大 percentage |
| 撤回灰度 | 删除 canary，默认版本保持旧版 |
| 全量切换 | 将 defaultVersion 改为新版，同时删除 canary |
| 全量回切 | 将 defaultVersion 改回仍在运行的旧版 |

已有 traffic schema 1 的服务级配置仍可读取。要使用入口规则，先升级所有网关和订阅 traffic 的 Java 调用方，然后将该 DataId 切换到 schema 2。旧读取器会拒绝 schema 2。初始化模板使用空的 `services`，`routeOverrides` 可省略。

各版本继续保存独立完整契约。若新版修改了客户端协议，参与灰度的客户端必须能使用该协议；网关不会自动把旧请求字段转换成新版字段。专用登录、刷新、退出、支付宝回调仍遵循上文的 HTTP 适配边界。有出站 Dubbo 调用的 Java 服务也订阅同一个 traffic。它们在各自的防腐层按目标服务和可信用户 ID 选版，并复用该版本的强类型 Dubbo 引用。内部 RPC 的基线、接入顺序和回滚操作见[服务发布号与 RPC 契约共存约定](../../服务发布号与RPC契约共存约定.md)。

## 发布前检查与回切

1. 先登记服务，确认目标实例已上线。导出当前 traffic 原文作为回切文件，在副本上修改。文件须包含全部拟生效的规则，省略一个服务会撤销该服务规则。
2. 在网关目录运行第一条命令。预检复用网关的解析、入口冲突检测和执行计划编译，并检查 HTTP 对应版本的可用节点及 Dubbo 引用是否可用。只检查候选文件引用的目标，不调用业务方法。空路由清单无法推断内部接口，使用 `-internal` 指定一个代表性接口，按空 Dubbo group、发布号作为接口版本检查。配置不含这类服务时去掉此参数。
3. 核对候选文件、当前配置与备份，确认无误后才用第二条命令。将占位值替换为首次输出的 `currentSha256`，保留同一候选文件。命令会重新检查，目录变更或 traffic 并发修改时停止。Nacos CAS 仅保护 traffic 本身，目录、实例和各进程并不组成一个事务。
4. 对比工具输出的 `candidateSha256` 与每个网关和 Java 消费实例的 `trafficSha256`。摘要按配置原文的 UTF-8 字节计算，包含空格换行。Java 仅执行服务规则。检查代表性接口后再停旧版。需要回切时，用备份重复预检和提交，使用当时的当前摘要。

```sh
cd group-buy-market-gateway
go run ./cmd/traffic -file /tmp/traffic.json \
  -internal group-buy-market-groupbuy=com.github.chenzm77.groupbuy.api.IGroupBuyService
go run ./cmd/traffic -file /tmp/traffic.json \
  -internal group-buy-market-groupbuy=com.github.chenzm77.groupbuy.api.IGroupBuyService \
  -publish-if '<currentSha256>'
```

直接在控制台修改会绕过预检。工具不检查所有内部接口的契约兼容性，也无法保证发布后服务始终在线。若命令提示写后确认失败，先读取 Nacos 核对结果。

## 分阶段验证与切换

本批包含模型、并发发布、失败恢复、十二个 Spring 注册入口及真实 Dubbo TCP 泛化调用的测试。另在临时启动的官方 Nacos 2.5.1（embedded 存储）上验证首次创建、十二版本并发登记和同版本契约冲突。外部 MySQL 存储分支已核对源码，尚未实测。另用隔离的 Java Dubbo 3.3.6 探针和 Go 网关联调，验证清单自动发布、应用级发现、双版本调用与回切。

Go 测试覆盖 schema 3 服务清单和 schema 2 总目录校验、版本共存、默认切换与回切、版本独立接口、动态订阅增删、失败保留旧表和恢复、并发请求快照一致性。HTTP 集成测试用真实 Synchronizer/Router 验证切换后权限与 DTO 契约改变、在途请求继续使用旧版，以及缺失接口不回退；配置源和 RPC 对端使用内存替身。真实 Dubbo-go SDK 的本机报文测试还验证了两个版本引用交替调用时的版本与 DTO 类型隔离；完整商城业务部署仍需另行验证。灰度测试额外覆盖指定用户、稳定分桶固定向量、扩量不移出原有用户、配置撤回与全量提升、可信身份与权限校验分离、Session 单次查询、PUBLIC 不透传灰度身份，以及身份查询期间更新 traffic 的快照一致性。

旧 Nacos catalog 是 schema 1 时，发布器拒绝覆盖它；初始化脚本也会跳过已有配置。正式切换应在新版网关就绪后，备份旧目录、明确迁移为空的 schema 2 目录，再启动对应版本服务完成登记，并配置默认版本。不能只运行旧初始化脚本就认为已有环境完成迁移。

### 可复现的真实 Nacos 验证

准备独立 Nacos 2.5.1 测试实例后，显式运行：

```bash
mvn -pl group-buy-market-gateway-support -am \
  -Dtest=NacosGatewayApiPublisherIT -Dsurefire.failIfNoSpecifiedTests=false \
  -Dgateway.test.nacos=127.0.0.1:18848 test
```

该测试使用随机 Group，只清理本次创建的配置，不启动或修改业务服务。普通单元测试不会自动连接 Nacos。

## 跨项目接入

[网关项目接入指南](../../group-buy-market-gateway/examples/README.md) 提供弹幕、Agent 两套独立 Nacos Group 的配置。schema 3 路由可选 `host`，HTTP 支持路径模板与末尾 `**`。schema 2 Traffic 可通过 `gatewayPolicies` 热更新已有接口的限流和超时，`routeOverrides` 可按入口选择非用户分桶。Java RPC 仍只读取 `services`。启用新字段前需先升级相应的读取方。

## HTTP 服务示例

HTTP 示例位于 `group-buy-market-gateway/testdata/contracts/schema3-http.json`，不会由初始化脚本导入；按实际服务名称、版本与实例注册元数据配置后再登记。HTTP 路由只声明目标路径、转发模式和超时。HTTP 服务使用 Manifest 的服务名在网关配置的 `NACOS_HTTP_GROUP`（默认 `GROUP_BUY_MARKET_HTTP`）注册 HTTP 监听端口，实例元数据填写 `serviceVersion`；HTTPS 实例同时填写 `scheme=https`。扩缩容只需更新注册中心中的实例。
