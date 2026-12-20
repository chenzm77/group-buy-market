# Elasticsearch 一次性初始化

本目录是 `es-init`：等 Elasticsearch 就绪后，创建本项目需要的初始资源，成功退出。它不负责启动 ES，不是常驻服务，也不修改任何业务服务的代码。

适用于本项目当前的 Elasticsearch 8.x、自建单节点开发/演示环境，不面向 Elastic Serverless。Search 当前使用的 Java Client 为 8.11.4；ES、Logstash、Kibana 的具体镜像版本留到部署时统一确定。

## 创建什么

| 顺序 | ES 资源 | 本地文件 | 用途 |
|---|---|---|---|
| 1 | ILM 策略 `gbm-app-logs-retention` | `policies/application-log-retention.json` | 日志索引创建满七天后，允许 ES 自动删除 |
| 2 | 模板 `gbm-spu-template` | `templates/spu-template.json` | 定义 Search 当前 `spu_index` 的字段类型、分词和分片配置 |
| 3 | 模板 `gbm-app-logs-template` | `templates/application-log-template.json` | 所有服务共用的日志字段和保留策略 |
| 4 | 商品索引 `spu_index` | `indices/spu-index.json` | 根据已经安装的商品模板创建空索引 |

已有资源全部跳过，绝不覆盖现有模板、策略或 Mapping，不删除或重建商品索引。只有 GET 返回 404 才创建；401、403、服务端错误和通信失败不会被当作“不存在”。每次写入检查 HTTP 状态和 `acknowledged`。

若执行中途失败，修复问题后可以重跑，前面已经创建的资源会跳过。PUT 超时可能实际已经成功，脚本会退出失败，重跑时再确认。此脚本约定由一个初始化任务执行，不设计多初始化器并发发布。

注意：**初始化不是配置升级机制**。改了本地 JSON 后重跑，不会覆盖远端已有资源；远端存在也不代表内容和本地一致。后续 Mapping 演进、历史数据重建需要单独处理，不在本脚本中自动迁移。

## 商品索引约定

- 索引名继续使用 Search 常量中的 `spu_index`，不额外引入别名或版本化索引。
- `spu-index.json` 是空对象，这是有意的：创建索引时继承模板，不重复维护两份 Mapping。
- `minPrice` 保存已启用 SKU 的最低普通价。`pricePeriods` 使用 `nested` 保存各个普通购买和拼团时段，价格单位为分，起止时间为 Unix 秒。拼团筛选和价格排序在 ES 分页前完成。
- Goods 在商品、SKU、规格或活动变更时推进同一 SPU 的 `productVersion`。Search 按该版本更新商品字段，销量独立使用 `projectionVersion`。两类更新只接受各自更高的版本。
- 下架和物理删除后保留不可展示的版本记录，查询只返回 `status = 1` 的文档。清理这些记录会丢失拦截旧快照的依据。
- 已使用旧商品模板的环境需要先更新模板和现有索引映射，再根据 Goods 的商品快照重建文档，补齐商品版本和活动排期。
- `spuName` 和 `tags` 使用 ES 内置 `cjk` 分词器，支持中文双字切分，不依赖 IK 等额外插件；它不是中文词典分词，效果优化留到有需要时再做。
- `mainImage` 仅保存在文档中，不用于搜索或排序。
- `dynamic: strict`：新增未声明字段会拒绝写入，防止商品字段被静默推断成错误类型。以后给文档加字段时必须同步规划 Mapping；已有索引不会因为修改模板而自动改变。
- 创建空索引不等于导入商品数据。现有 MQ 增量维护机制不变；已有 MySQL 商品的全量重建不在本次范围内。

## 日志索引约定

日志使用普通的按日索引，而不是 Data Stream：

```text
gbm-app-logs-2026.10.14
gbm-app-logs-2026.10.15
```

脚本只安装模板和保留策略，不提前创建每天的索引。日志发送端第一次往当天索引写入时，由 ES 自动创建并应用模板。ES 的 `action.auto_create_index` 必须允许 `gbm-app-logs-*`，写入账号也要具备相应权限；脚本不修改集群级的自动创建设置。

所有服务共用索引，通过 `serviceName` 区分服务。日志模板显式声明：

- `@timestamp`：日期类型；当前 User 日志试点按此事件时间、UTC 日期确定索引名称。
- `serviceName`、`environment`、`level`、`logger_name`、`thread_name`：精确筛选字段。
- `message`：全文搜索；`stack_trace`：保留原文，但不建立搜索索引。
- `traceId`、`spanId`、`requestId`、`orderId`、`userId`：精确筛选字段，ID 在日志中按标识字符串处理。
- `event`、`httpMethod`、`path`：网关请求事件与接口；`status` 为整数，`durationMs` 为浮点毫秒数，`responseBytes` 为响应体字节数。
- `targetService`、`targetVersion`：网关选中的后端服务及版本；`errorType`、`errorCode`、`errorCategory`、`rpcMethod`、`dataId`：错误与配置定位字段，均按 `keyword` 精确筛选。
- `@version` 和 `level_value`：兼容 Logstash Logback Encoder 的常见默认字段。

项目结构化日志采用顶层扁平字段，每条日志只输出适用的信息，无需填满模板。模板版本 3 仅新增 `targetService/targetVersion/errorCode/errorCategory/rpcMethod/dataId` 六个字段，Java 服务现有字段与类型保持兼容。已有环境升级需更新远端模板，并为已有日志索引增加对应 mapping；修改模板仅影响后续新建索引，新增 mapping 不会自动为旧文档补建字段索引。

`dynamic: false` 表示其他字段仍保留在 `_source` 中，但不自动建立搜索字段，不会因为新字段拒收整条日志，也不会无限膨胀 Mapping。需要检索的新字段以后再显式添加。

七天是**索引创建时间起算的保留周期**，不是每条日志时间戳起算，不是到点立即删除；ES 的 ILM 后台任务执行删除。不使用 rollover，不设置 rollover alias。这里只配置了到期删除，尚未接入日志就不会产生任何日志索引。

日志投递已选择由应用的 Elasticsearch Appender 直写 ES，不要求 Logstash、Filebeat 或 Kafka。当前只在 User 服务试点，见 [User ES 日志接入说明](../../group-buy-market-user/ES日志接入说明.md)。Appender 只写日志，不管理模板、ILM 或索引别名；实际生命周期仍由本目录模板绑定的策略负责。

## 单节点默认值

两份模板都是一个主分片、零副本，降低个人项目的资源开销，**不提供副本容灾**。商品和日志索引独立，但仍共享同一 ES 的 CPU、内存、磁盘。

将来多节点部署时应明确调整副本数；仅修改模板不会修改已有索引的副本配置。

## 直接运行脚本

脚本使用 POSIX `sh`，需要 `curl`、`jq`、`mktemp`（不需要 Java、Python 或 Bash）。Linux/WSL 或具备这些工具的 Git Bash 中运行：

```sh
ES_URL=http://127.0.0.1:9200 sh deploy/elasticsearch/init-elasticsearch.sh
```

使用 ES 内置账号和 HTTPS 的例子：

```sh
ES_URL=https://elasticsearch:9200 \
ES_USERNAME=elastic \
ES_PASSWORD="$MY_ES_PASSWORD" \
ES_CA_CERT=/certs/http_ca.crt \
sh deploy/elasticsearch/init-elasticsearch.sh
```

凭证只通过环境变量传入，CA 文件是 HTTPS 证书信任配置，不是密码文件。脚本不使用 `-k` 跳过证书校验，也不在日志中打印密码。未提供账号密码时按无需认证的环境运行；如果只提供其中一个，会报错。

| 环境变量 | 默认值 | 说明 |
|---|---|---|
| `ES_URL` | `http://127.0.0.1:9200` | ES HTTP 地址；容器里应填写 ES 服务名，例如 `http://elasticsearch:9200` |
| `ES_USERNAME` / `ES_PASSWORD` | 空 | 必须同时提供；账号须能查看集群健康、管理模板/ILM、创建和检查商品索引 |
| `ES_CA_CERT` | 空 | 可选的 PEM CA 证书路径，按容器内路径填写 |
| `ES_WAIT_ATTEMPTS` | `60` | 最多进行多少次 ES 就绪检查 |
| `ES_WAIT_INTERVAL_SECONDS` | `2` | 就绪检查之间的等待秒数 |
| `ES_CONNECT_TIMEOUT_SECONDS` | `3` | 单次连接超时秒数 |
| `ES_REQUEST_TIMEOUT_SECONDS` | `15` | 单次 HTTP 请求总超时秒数 |

就绪要求集群为 yellow 或 green 且健康检查没有超时。连接失败和 red 状态会在次数上限内等待重试；401/403 立即失败。**资源创建阶段不无限重试**，失败返回非零退出码，不能继续把 Search/Logstash 当成初始化成功来启动。

## 作为一次性容器

这里只提供初始化器自己的 Dockerfile，不包含业务镜像、ES 镜像或整套 Compose：

```sh
docker build -t group-buy-market-es-init:dev deploy/elasticsearch
docker run --rm --network YOUR_PROJECT_NETWORK \
  -e ES_URL=http://elasticsearch:9200 \
  group-buy-market-es-init:dev
```

`YOUR_PROJECT_NETWORK` 替换成实际网络名。启用认证时继续通过容器环境变量传凭证；HTTPS 时挂载 CA 证书并设置 `ES_CA_CERT`。

未来 Compose 接线：ES 就绪 → `es-init` 成功退出（`service_completed_successfully`）→ Search / Logstash 启动。初始化器不需要常驻或配置 `restart: always`。ES 数据目录需要持久化；普通重启不丢资源，换成空数据卷才是新环境。

## 验证

下面的测试不需要 ES 或 Docker，启动本机模拟 HTTP 服务，执行真实脚本，检查初始化顺序、幂等、错误和就绪重试。需要 Node.js、`sh`、`curl`、`jq`：

```sh
node deploy/elasticsearch/tests/test-init.mjs
```

Windows 可用 `ES_INIT_TEST_SHELL` 指定 Git 的 `sh.exe`。这不取代真正 ES 对模板、分词器和 ILM 的验证。真实部署后可检查：

```text
GET /_index_template/gbm-spu-template
GET /_index_template/gbm-app-logs-template
GET /_ilm/policy/gbm-app-logs-retention
GET /spu_index/_mapping
GET /spu_index/_settings
```

首次初始化后应只有商品索引，不应已经存在按日的日志索引。Kibana Data View、Logstash Pipeline、各服务 Logback 配置以及完整链路追踪均未在本次引入。

参考：[ES 模板](https://www.elastic.co/docs/manage-data/data-store/templates)、[内置语言分词器](https://www.elastic.co/docs/reference/text-analysis/analysis-lang-analyzer)、[ILM 生命周期](https://www.elastic.co/docs/manage-data/lifecycle/index-lifecycle-management/index-lifecycle)、[Logstash Elasticsearch 输出](https://www.elastic.co/docs/reference/logstash/plugins/plugins-outputs-elasticsearch)。
