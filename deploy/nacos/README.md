# Nacos 初始配置

本目录保存 group-buy-market 在全新 Nacos 环境中的初始配置，以及一次性初始化脚本。

本目录负责 Nacos 配置资产和配置导入，不包含 Dockerfile、Docker Compose。十二个 Java 服务均通过 Spring Boot ConfigData 加载这里的普通 YAML；Order 和 Goods 的 Sentinel JSON 仍由专用数据源读取。

## 约定

- Nacos Server：2.5.x
- Namespace：`group-buy-market-dev`
- Group：`GROUP_BUY_MARKET`
- 配置格式：主配置与普通扩展使用 YAML；Sentinel 规则使用 JSON 数组
- DataId：配置文件的文件名，例如 `group-buy-market-order.yaml`
- 初始化策略：配置不存在时创建，已经存在时跳过，绝不覆盖 Nacos Web 控制台中的现有配置

## 目录结构

```text
deploy/nacos/
├── init-nacos.sh
└── configs/
    ├── shared/       # 多个服务共同使用的基础设施配置
    ├── services/     # 每个服务独有的启动配置
    ├── extensions/   # 复杂业务或外部平台配置
    └── gateway/      # 空发现目录与流量规则配置
```

目录只用于仓库内分类。上传到 Nacos 后，DataId 不包含目录名，所有配置都位于同一个 Namespace 和 Group 下。

## 配置装配关系

每个服务的本地 `application.yml` 已显式导入下列 YAML。Sentinel JSON 由它自己的数据源加载，不作为 Spring YAML 导入。

| 服务 | 共享配置 | 服务配置 | 扩展配置 |
|---|---|---|---|
| user | common、dubbo、mysql、rocketmq | group-buy-market-user.yaml | - |
| auth | dubbo、redis、rocketmq | group-buy-market-auth.yaml | group-buy-market-auth-aliyun.yaml |
| goods | common、dubbo、mysql、redis、rocketmq | group-buy-market-goods.yaml | Sentinel 熔断 JSON，见下文 |
| inventory | common、dubbo、mysql、redis、rocketmq | group-buy-market-inventory.yaml | - |
| groupbuy | common、dubbo、mysql、redis、rocketmq | group-buy-market-groupbuy.yaml | - |
| order | common、dubbo、mysql、redis、rocketmq | group-buy-market-order.yaml | group-buy-market-order-creation.yaml；Sentinel 限流 JSON，见下文 |
| payment | common、dubbo、mysql、rocketmq | group-buy-market-payment.yaml | group-buy-market-payment-alipay.yaml |
| fulfillment | common、dubbo、mysql、rocketmq | group-buy-market-fulfillment.yaml | - |
| refund | common、dubbo、mysql、rocketmq | group-buy-market-refund.yaml | - |
| search | dubbo、rocketmq | group-buy-market-search.yaml | group-buy-market-search-elasticsearch.yaml |
| marketing | common、dubbo、mysql、redis、rocketmq | group-buy-market-marketing.yaml | - |
| media | common、dubbo、mysql | group-buy-market-media.yaml | group-buy-market-media-oss.yaml |

共享配置对应的完整 DataId 均以 `group-buy-market-` 开头，例如表格中的 `common` 指 `group-buy-market-common.yaml`。

### Redis 认证

无密码时，Java 服务共享的 `group-buy-market-redis.yaml` 省略 `spring.data.redis.password`。空字符串会使 Redisson 向未启用密码的 Redis 发送 AUTH。

启用密码时，给 Java 服务设置 Spring Boot 环境变量 `SPRING_DATA_REDIS_PASSWORD`，Go 网关沿用 `REDIS_PASSWORD`。如需沿用 Java 服务原有的 `REDIS_PASSWORD`，可以在启用认证的 Nacos 环境中显式配置 `password: ${REDIS_PASSWORD}`，不设空值默认项。初始化脚本跳过已有的 DataId，已有环境需同步调整该配置。

### 服务启动加载

各服务本地只保留 `spring.application.name`、`spring.nacos.config` 连接信息和 `spring.config.import` 清单，顺序为公共配置、服务主配置、普通扩展配置；后导入的配置可以覆盖前面的同名属性。没有本地全量配置兜底。

加载使用官方独立组件 `com.alibaba.cloud:spring-alibaba-nacos-config:2023.0.3.4`，不引入 Spring Cloud BOM 或 Nacos Discovery starter；继续使用现有 Spring Boot 3.5.16、Dubbo 3.3.6 和统一的 Nacos Client 2.5.1。独立组件的属性前缀为 `spring.nacos.config`，不是 `spring.cloud.nacos.config`。

启动连接信息由环境变量覆盖，默认与初始化脚本一致：

- `NACOS_SERVER_ADDR=127.0.0.1:8848`，客户端地址，不带协议前缀。
- `NACOS_NAMESPACE=group-buy-market-dev`，是 Namespace ID。
- `NACOS_GROUP=GROUP_BUY_MARKET`。
- `NACOS_USERNAME`、`NACOS_PASSWORD`，未开启鉴权时留空。

普通配置在 Spring 创建数据库、Redis、Dubbo 等组件前加入 Environment；`${ENV_NAME:default}` 在服务进程内解析。数据库、Redis、RocketMQ、日志及业务参数都来自上述导入内容。Media 原有的 `MEDIA_DB_URL`、`MEDIA_DB_USERNAME`、`MEDIA_DB_PASSWORD` 覆盖项也保留在远程主配置中。

MySQL 统一采用单实例、服务独立库，默认名为 `group_buy_market_<服务名>`，由 [mysql-init](../mysql/README.md) 建库并执行各服务原始 SQL。覆盖 `*_DB_NAME` 时，初始化任务与业务服务必须使用相同值。已有 Nacos 的同名 DataId 不会被初始化器覆盖；本次库名默认值调整需要显式更新配置，不会自动迁移旧数据库的数据。

必须先初始化 Nacos 配置再启动服务。导入未加 `optional:`，读取异常不会静默退回本地全量配置。普通配置的 Bean 热刷新不属于本次改造范围；Sentinel 的规则动态更新和接口清单发布保持原机制。

## 运行初始化器

脚本需要 Bash 4+、`curl` 和 `jq`。Nacos 未开启鉴权时：

```bash
bash ./deploy/nacos/init-nacos.sh
```

Nacos 开启鉴权时：

```bash
NACOS_USERNAME=nacos \
NACOS_PASSWORD=nacos \
bash ./deploy/nacos/init-nacos.sh
```

可用环境变量：

| 变量 | 默认值 | 说明 |
|---|---|---|
| `NACOS_SERVER_URL` | `http://127.0.0.1:8848` | Nacos HTTP 地址，可以带或不带 `/nacos` |
| `NACOS_USERNAME` | 空 | Nacos 用户名；与密码同时提供时启用登录 |
| `NACOS_PASSWORD` | 空 | Nacos 密码 |
| `NACOS_NAMESPACE` | `group-buy-market-dev` | 目标 Namespace ID |
| `NACOS_NAMESPACE_NAME` | 与 Namespace ID 相同 | Namespace 展示名称 |
| `NACOS_GROUP` | `GROUP_BUY_MARKET` | 目标配置 Group |
| `NACOS_CONFIG_DIR` | 本目录下的 `configs` | 待上传配置目录 |
| `NACOS_WAIT_ATTEMPTS` | `60` | 等待 Nacos 健康的最大次数 |
| `NACOS_WAIT_INTERVAL_SECONDS` | `2` | 每次健康检查的间隔秒数 |

脚本执行过程：

1. 等待 Nacos 健康。
2. 在配置鉴权开启时登录并获取 AccessToken。
3. 检查 Namespace，不存在则创建。
4. 递归扫描 `configs` 下的 `.yaml`、`.yml`、`.json` 文件；发布前校验 JSON 语法。
5. 以文件名作为 DataId；已存在则跳过，不存在才发布。
6. 任一步骤失败时以非零退出码结束；全部成功时以 `0` 结束。

## 配置来源边界

这些文件是新环境的初始模板。首次导入后，运行期配置以 Nacos 中的数据为准，后续可直接在 Nacos Web 控制台修改。

外部平台密钥和密码不会以明文写入这些 YAML。配置中只保存 `${ENV_NAME:default}` 占位符，真实值后续由服务进程的环境变量提供。

`configs/gateway/` 包含 schema 2 的空 catalog 和 schema 2 的空 traffic。十二个服务启动后自动创建各自版本的完整契约并登记目录，不再维护逐服务占位文件。普通配置与 Sentinel 的管理方式不变。Go 网关动态加载各版本，traffic 的 `services` 指定整服务的默认版本，`routeOverrides` 可单独启用或迁移某个 HTTP 入口，可再添加 `canary` 配置指定用户和稳定比例灰度；初始化不自动选择版本；已有 schema 1 目录不会被初始化器或新发布器自动覆盖。协议和切换边界见 [网关契约说明](GATEWAY-API.md)。

## Sentinel：两处本地保护

只引入 `sentinel-core` 与官方 `sentinel-datasource-nacos`，没有 Dashboard、Token Server、Spring Cloud Alibaba starter 或全局 Dubbo Sentinel 过滤器。Domain/Application 的业务编排不变。

| 服务 | 资源名称 | 规则 DataId | 执行位置 |
|---|---|---|---|
| Order | `order.createOrder` | `group-buy-market-order-sentinel-flow.json` | `OrderServiceRpc.createOrder`，进入 TCC 前 |
| Goods | `goods.queryUserCoupons` | `group-buy-market-goods-sentinel-degrade.json` | `MarketingCouponProviderImpl.queryAvailableCoupons`，实际 RPC 前 |

规则文件位于 `configs/extensions/`，仍使用同一个 Namespace 和 Group。文件名是项目约定，不是 Sentinel 默认发现机制。

### 初始演示规则

- Order：单实例 10 QPS，直接拒绝，不排队、不做集群限流。超过规则时抛出 `ORDER_CREATION_RATE_LIMITED`（`0010` / `UNAVAILABLE`），不会进入创建流程或预占资源。客户端稍后重试应沿用原 requestId。
- Goods：最近 10 秒内至少 10 次实际调用，异常比例超过 50% 时打开熔断器 5 秒，之后由 Sentinel 半开探测恢复。规则中的 `grade=1` 是异常比例，`count=0.5` 是比例阈值。
- 券查询 RPC 超时为 1,000ms，自动重试次数为 0。故障和熔断都进入原有的券信息不可用处理，商品详情保留，`couponInfoAvailable=false`。不把不可用伪装成“用户没有券”。

这些数字是教学演示起点，不是压测或生产容量结论。后续在 Nacos Web 中调整对应 JSON 即可，不需要重启业务服务。发布 `[]` 可以显式移除该类规则；删除配置、空内容、非法 JSON 或无效规则参数不是合法的停用方式。

### 主配置与连接信息

服务主配置中的 `sentinel.nacos` 只登记坐标：`server-addr`、`namespace`、`group`、鉴权信息及 `flow-data-id` / `degrade-data-id`。基础设施配置类创建官方数据源，将规则绑定到对应 RuleManager，并在关闭应用时关闭数据源。运行中的错误规则更新会被拒绝，保留上一份有效规则。

两服务通过本地导入清单加载远程主配置中的 `sentinel.nacos` 坐标；本地不再重复保存这些设置。随后 Sentinel 的专用数据源按这些坐标加载规则 JSON。规则不作为 Spring YAML 导入，也不在代码中重复加载默认阈值。

| 服务进程环境变量 | 默认值 | 用途 |
|---|---|---|
| `SENTINEL_ENABLED` | `true` | 是否创建 Nacos 规则数据源；`false` 用于显式关闭此接入 |
| `NACOS_SERVER_ADDR` | `127.0.0.1:8848` | Java 客户端连接地址，不带 `http://` 或 `nacos://` |
| `NACOS_NAMESPACE` | `group-buy-market-dev` | Namespace ID，与初始化器保持一致 |
| `NACOS_GROUP` | `GROUP_BUY_MARKET` | Group，与初始化器保持一致 |
| `NACOS_USERNAME` / `NACOS_PASSWORD` | 空 | 开启鉴权时同时提供，不在仓库保存真实值 |

注意：初始化脚本使用 `NACOS_SERVER_URL`（HTTP API 地址）；Java 数据源使用 `NACOS_SERVER_ADDR`（客户端地址）；Dubbo 原有的 `NACOS_ADDRESS` 是注册地址。这是不同客户端需要的格式，不要混用。Nacos 2.x Java 客户端还需要能够连接 Nacos 的 gRPC 端口，默认主端口 8848 对应 9848。

### 启动顺序与验证

1. 启动 Nacos，执行 `init-nacos.sh`，确认两个 JSON DataId 已发布。
2. 以相同 Namespace、Group 和必要鉴权环境变量启动两服务。
3. 默认启用时，首次读不到有效规则会明确启动失败，不会静默变成无保护。应用已经成功加载规则后，暂时断开配置中心不会主动清空本地规则；重启时仍需正确加载。
4. 查看 Order 并发请求的放行与 `0010` 拒绝；用相同 requestId 进行重试，观察既有幂等流程。
5. 在测试环境模拟 Marketing 券查询异常，达到样本量后确认 Goods 不再发起该调用，同时仍返回详情与券信息不可用标记；恢复后观察半开探测。

初始化器仍只创建缺失配置，绝不覆盖已有配置。因此后续修改仓库模板再运行初始化器，不会自动更新已有规则；运行期调整请在 Nacos Web 进行。

