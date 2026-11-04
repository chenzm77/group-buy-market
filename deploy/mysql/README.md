# MySQL 一次性初始化

部署形态为 **一个 MySQL 实例，各服务一个独立数据库**。本目录只是一次性 `mysql-init` 任务，连接已有 MySQL，完成后退出；不会再启动一个 MySQL Server。

## 创建哪些库

所有使用 MySQL 的服务统一默认命名为 `group_buy_market_<服务名>`：

| 服务 | 默认数据库 | 可覆盖环境变量 |
|---|---|---|
| user | group_buy_market_user | USER_DB_NAME |
| goods | group_buy_market_goods | GOODS_DB_NAME |
| inventory | group_buy_market_inventory | INVENTORY_DB_NAME |
| groupbuy | group_buy_market_groupbuy | GROUPBUY_DB_NAME |
| marketing | group_buy_market_marketing | MARKETING_DB_NAME |
| order | group_buy_market_order | ORDER_DB_NAME |
| payment | group_buy_market_payment | PAYMENT_DB_NAME |
| fulfillment | group_buy_market_fulfillment | FULFILLMENT_DB_NAME |
| refund | group_buy_market_refund | REFUND_DB_NAME |
| media | group_buy_market_media | MEDIA_DB_NAME |

Auth 使用 Redis，Search 使用 ES，Gateway 也不使用 MySQL，不创建这些空库。已有 SQL 文件仍是表结构和必要 DML 的唯一来源，不复制一套 SQL 到 deploy；建库由本脚本完成，`mysql --database=...` 选择目标库。

`*_DB_NAME` 与 Nacos 主配置使用相同名称和默认值。初始化任务和对应业务容器需要收到相同的覆盖值；Media 若另外指定 `MEDIA_DB_URL`，URL 中的库名也必须保持一致。自定义库名只允许最多 64 位的小写字母、数字和下划线，字母开头；空值、重复库名或不安全字符会在连接 MySQL 之前被拒绝。

## 执行流程

```text
检查全部库名与 SQL 文件
    → 等待 MySQL 可认证并可执行 SELECT 1
    → 为各服务 CREATE DATABASE IF NOT EXISTS
    → 向各自库依次执行原始 SQL（DDL + 初始化 DML）
    → 全部成功退出
    → 再启动业务服务
```

使用 MySQL 8.x 的 `utf8mb4` / `utf8mb4_0900_ai_ci`。初始化账号需要创建目标数据库、表、索引和写入种子数据的权限。SQL 失败立即停止，不使用 `--force` 继续执行；MySQL DDL 可能已提交，不承诺跨脚本事务回滚。

当前建表使用 `IF NOT EXISTS`，号段初始化使用 `INSERT IGNORE`，允许修复失败原因后重跑，不主动重置号段或清理业务数据。但**重跑不等于版本迁移**：本地修改字段不会自动 ALTER 已存在的表，后续升级需要另做增量变更。部署时安排一个初始化任务，不同时启动多个初始化器。

## 如何运行

直接运行需要 Bash 4+ 和 MySQL 客户端；先在环境中配置：

```text
MYSQL_HOST=mysql
MYSQL_PORT=3306
MYSQL_INIT_USERNAME=root
MYSQL_INIT_PASSWORD=<初始化账号密码>
```

然后从仓库执行：

```text
bash deploy/mysql/init-mysql.sh
```

也支持用 `MYSQL_ROOT_PASSWORD` 或 `MYSQL_PASSWORD` 提供初始化密码，优先级为 `MYSQL_INIT_PASSWORD` > `MYSQL_ROOT_PASSWORD` > `MYSQL_PASSWORD`。凭证写入权限受限的临时客户端配置，退出时删除，不作为命令行参数或脚本日志输出。也可设置 `MYSQL_INIT_DEFAULTS_FILE`，指向已有的 MySQL `[client]` 配置/Secret 文件，在其中设置用户、密码及所需 TLS 选项；脚本不会删除外部文件。

等待参数为 `MYSQL_WAIT_ATTEMPTS=60`、`MYSQL_WAIT_INTERVAL_SECONDS=2`，单次连接超时 3 秒。默认只用 `127.0.0.1`，容器初始化时改为 MySQL 的内网服务名。

## 容器

构建上下文必须是仓库根目录，才能复制各服务原始 SQL：

```text
docker build -f deploy/mysql/Dockerfile -t group-buy-market/mysql-init .
```

镜像默认使用 MySQL 8.4 客户端，可用构建参数 `MYSQL_IMAGE` 指定统一版本/镜像摘要。ENTRYPOINT 运行初始化脚本，不运行 mysqld；各原始 SQL 按原目录复制，脚本在本地和镜像内使用同一套路径。

最终 Compose 中应是 `mysql` 健康后执行 `mysql-init`，业务服务等待 `mysql-init` 成功退出。MySQL 的 `/var/lib/mysql` 仍需持久卷；本次不生成整套 Compose，不启动容器或执行真实 SQL。

## 与已有环境的边界

这次把 User/Goods/Inventory/Groupbuy/Marketing 的默认共库名，以及 Media 的旧默认名，调整为上述独立库。**只改变配置资产，不会自动把旧库中的数据搬过去。** 已有数据需要单独制定备份和迁移步骤，不能直接切换后以为空库就是初始化成功。

Nacos 初始化器会跳过已有 DataId，因此已有 Nacos 环境必须显式更新对应服务主配置；只改仓库 YAML 或重跑 `init-nacos.sh` 不会覆盖已有配置。

本脚本不创建服务账号、不改密码或授权。当前共享 MySQL 配置仍允许开发环境的统一账号；正式部署应分别配置只可访问本服务库的账号，避免权限层面跨库访问。服务间业务通信继续走 RPC/MQ，不因为共享物理实例而直接跨库 JOIN 或跨服务事务。单实例仍共用 CPU、IO、连接容量和故障域，这是与物理分实例的区别，不影响数据归属边界的设计。

## 验证

```text
node --test deploy/mysql/tests/test-init.mjs
```

测试检查 SQL/库名与 Nacos 对齐、Bash 语法，并用 Bash 函数替身模拟 mysql，验证十库分发、环境覆盖、非法/重复库名、认证失败和执行失败退出。不连接真实数据库，不证明 SQL 已经过真实 MySQL 解析，也不代替 Docker 构建和部署验收。
