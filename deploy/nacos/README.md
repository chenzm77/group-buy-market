# Nacos 初始配置

本目录保存 group-buy-market 在全新 Nacos 环境中的初始配置，以及一次性初始化脚本。

当前实现只负责 Nacos 配置资产和配置导入，不包含 Dockerfile、Docker Compose，也不修改各业务服务现有的启动配置。

## 约定

- Nacos Server：2.5.x
- Namespace：`group-buy-market-dev`
- Group：`GROUP_BUY_MARKET`
- 配置格式：YAML
- DataId：配置文件的文件名，例如 `group-buy-market-order.yaml`
- 初始化策略：配置不存在时创建，已经存在时跳过，绝不覆盖 Nacos Web 控制台中的现有配置

## 目录结构

```text
deploy/nacos/
├── init-nacos.sh
└── configs/
    ├── shared/       # 多个服务共同使用的基础设施配置
    ├── services/     # 每个服务独有的启动配置
    └── extensions/   # 复杂业务或外部平台配置
```

目录只用于仓库内分类。上传到 Nacos 后，DataId 不包含目录名，所有配置都位于同一个 Namespace 和 Group 下。

## 配置装配关系

每个服务最终接入 Nacos Config 时，应按需要导入下列配置。当前任务不修改服务的 `application.yml` 和 Maven 依赖。

| 服务 | 共享配置 | 服务配置 | 扩展配置 |
|---|---|---|---|
| user | common、dubbo、mysql、redis | group-buy-market-user.yaml | - |
| auth | dubbo、redis | group-buy-market-auth.yaml | group-buy-market-auth-aliyun.yaml |
| goods | common、dubbo、mysql、redis、rocketmq | group-buy-market-goods.yaml | - |
| inventory | common、dubbo、mysql、redis、rocketmq | group-buy-market-inventory.yaml | - |
| groupbuy | common、dubbo、mysql、redis、rocketmq | group-buy-market-groupbuy.yaml | - |
| order | common、dubbo、mysql、redis、rocketmq | group-buy-market-order.yaml | group-buy-market-order-creation.yaml |
| payment | common、dubbo、mysql、rocketmq | group-buy-market-payment.yaml | group-buy-market-payment-alipay.yaml |
| fulfillment | common、dubbo、mysql、rocketmq | group-buy-market-fulfillment.yaml | - |
| refund | common、dubbo、mysql、rocketmq | group-buy-market-refund.yaml | - |
| search | dubbo、rocketmq | group-buy-market-search.yaml | group-buy-market-search-elasticsearch.yaml |
| marketing | common、dubbo、mysql、rocketmq | group-buy-market-marketing.yaml | - |
| media | common、dubbo、mysql | group-buy-market-media.yaml | group-buy-market-media-oss.yaml |

共享配置对应的完整 DataId 均以 `group-buy-market-` 开头，例如表格中的 `common` 指 `group-buy-market-common.yaml`。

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
4. 递归扫描 `configs` 下的 `.yaml` 文件。
5. 以文件名作为 DataId；已存在则跳过，不存在才发布。
6. 任一步骤失败时以非零退出码结束；全部成功时以 `0` 结束。

## 配置来源边界

这些文件是新环境的初始模板。首次导入后，运行期配置以 Nacos 中的数据为准，后续可直接在 Nacos Web 控制台修改。

外部平台密钥和密码不会以明文写入这些 YAML。配置中只保存 `${ENV_NAME:default}` 占位符，真实值后续由服务进程的环境变量提供。

