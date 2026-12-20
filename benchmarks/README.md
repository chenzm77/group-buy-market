# 拼团商城压测记录

[Dubbo 原生虚拟线程对照](results/virtual-threads/README.md) · [固定流量升降压与商品详情异步对照](results/pressure/README.md) · [新增系统压测报告](results/system/README.md) · [全服务复跑指南](system/README.md) · [系统实测数据](results/system/metrics.md)

[打开完整报告](results/report.html) · [环境与数据规模](results/environment.txt) · [逐轮结果](results/)

2026-12-18，Apple M5，10 核，16 GiB 内存。应用和发压端都在同一台 Mac 上，Docker Desktop 为 MySQL 与 Redis 提供约 7.75 GiB 共享内存。记录对应项目提交 `85fec44` 的业务代码。测试驱动、测试用 Java 服务和 Go 编译覆盖文件都在本目录。

## 最有价值的三组证据

**1. 缓存失效后，多少请求会真的回源？** 同时放行 500 个任务读取同一失效商品，普通 Cache Aside 在 10 轮中每轮触发 500 次商品仓储加载，项目实现每轮仅触发 1 次，两组各 5,000 次读取全部成功。单轮 P99 的中位数从 198.06 ms 降到 43.21 ms。暂停一次已读旧价的加载，让新价先提交并回填，再恢复旧请求。普通缓存 30 次都被旧值覆盖，项目实现 30 次都保住了新价。

**2. 争抢库存时业务结果是否正确？** 64 并发提交 10,000 个不同订单争抢 1,000 件同款商品，成功预占 1,000 件，其余 9,000 次返回库存不足。另对同一订单发起 500 次请求，均返回成功，只冻结 1 件。1,000 组 Try 与 Cancel 竞争后，所有预占记录均已取消，库存和活动额度全部恢复，后续 1,000 次迟到的 Try 均被拒绝。

**3. 跨语言请求可以跑到什么水平？** 在 48 并发下，HTTP 请求经过 Go 网关、Dubbo-go 泛化调用、Java Dubbo 服务后读取 Redis 商品快照，6 个 10 秒窗口合计 954,584 次，响应校验失败 0 次，平均 15,906 次/秒。各窗口 P99 为 5.70–8.27 ms。这个数字只适用于短响应、固定后端和预热缓存的测试接口。完整商品详情还要聚合库存、活动和拼团等数据。

**独立复测。** 换一套空数据库和缓存，重新启动网关与 Java 进程。跨语言快照读取复测 951,981 次，响应校验失败 0 次，平均 15,862 次/秒。HTTP 缓冲区对照复测中每请求分配仍下降 71.0%，吞吐中位数提高 19.2%，P99 只改善 2.2%，第 2 轮复用组吞吐低于原路径。两次实验中内存分配的改善最稳定。[复测原始数据](results/repeat/gateway.csv) · [Java 服务退出结果](results/repeat/provider.txt)

## 读结果时最容易误解的地方

- **缓存热读和缓存保护要分开看。** 100 并发时，直读 MySQL、普通缓存、项目令牌缓存的三轮成功吞吐中位数依次为 2,395、47,029、46,286 次/秒。项目缓存约为直读的 19.3 倍，但其中一轮只有 25,288 次/秒。数据不足以声称令牌能提高热命中吞吐。数据库组的延迟包含等待 16 个连接的时间。
- **回源保护有可用性成本。** 额外注入 50 ms 加载延迟时，令牌组 5,000 次请求都成功。注入 500 ms 时，加载者在每轮完成 1 次读取，另外 499 个等待者超过 400 ms 等待预算，返回 `PRODUCT_DETAIL_BUSY`。这组数据体现了主动拒绝的代价。没有模拟 Redis 宕机。
- **热点库存受到行锁竞争影响。** 32 并发、每轮 3,000 笔预占，单 SKU 与 100 个 SKU 轮询的成功吞吐中位数为 838 与 2,022 笔/秒，P99 为 298.23 与 66.45 ms。InnoDB 行锁等待次数中位数为 2,996 与 188。这个比较能说明热点竞争成本，无法得出完整订单 TPS。
- **网关各路径的工作量不同。** 48 并发时 HTTP 代理、叠加鉴权、再叠加限流分别为 42,558、21,436、12,822 次/秒。后两项分别增加 Redis 会话与封禁校验、用户滑动窗口。Dubbo 公开回显为 40,442 次/秒。HTTP 与 Dubbo 使用不同后端，不据此给协议排名。
- **定位并验证了一项优化。** [网关分配采样](results/alloc.txt) 中 `ReverseProxy.copyBuffer` 占所有模式合计分配字节的 52.80%。用 Go 编译覆盖在一个测试进程里增加复用 32 KiB 缓冲区的路由，和原路径交替跑 4 轮。32 并发下每请求分配从 45,810 B 降至 13,276 B（−71.0%），吞吐从 41,502 提升至 53,062 次/秒（+27.9%），P99 从 2.48 降到 1.84 ms。仅为小响应 HTTP 代理实验，未应用到项目网关。原有路由微基准另行复测，匹配与选版从 400 B、7 次分配降至 48 B、1 次分配，详见 [route.txt](results/route.txt)。

## 怎么复跑

在仓库根目录执行。需要 Docker Compose v2 或更高、JDK 21、Maven、与网关模块匹配的 Go、Python 3.9+、Bash 和 OpenSSL。首轮需要可用的依赖仓库，环境脚本兼容本机 Docker Desktop 和 IntelliJ 内置 Maven 路径。测试驱动按 macOS 编写，未在 Linux 和 Windows 上验证。

```bash
# 验证建库、编译、调用、业务断言和清理，不用于报告性能
QUICK=1 bash benchmarks/run.sh all

# 完整测试，包含 HTTP 缓冲区对照和 6 个 10 秒窗口
bash benchmarks/run.sh all

# 也可以只运行一个部分
bash benchmarks/run.sh goods
bash benchmarks/run.sh inventory
bash benchmarks/run.sh gateway
```

每次在 `benchmarks/.work/run-XXXXXXXX/` 生成独立结果，完整测试结束会生成 `report.html`。已有依赖缓存时可以使用 `GOPROXY=off MVN_FLAGS=-o` 离线构建。已有结果可直接在仓库根目录用 `python3 benchmarks/report.py benchmarks/results` 重新汇总，无需启动服务。日常复跑不覆盖本次留存数据。

Compose 使用独立项目名、回环地址随机端口和一次性数据卷，直接加载项目 Goods 和 Inventory 建表脚本以及 [seed.sql](seed.sql)。脚本正常退出会停止并删除专用容器和卷。在同一份工作区内请串行运行。若进程被强制终止，确认没有压测在运行后，可在 `benchmarks/` 下执行 `source env.sh && docker compose down -v` 清理该专用环境。临时编译副本、运行日志和本地测试密码保存在被 Git 忽略的 `.work/`，不要上传该目录。

## 测量设计与复核入口

| 测试 | 负载与断言 | 文件 |
| --- | --- | --- |
| 商品热读 | 10 万 SPU、20 万 SKU、10 万规格键、20 万规格值。热集为前 100 个 SPU，每种方式预热 3 秒。10/50/100/200/500 并发，每组 3 × 5 秒，轮换测量顺序。校验商品 ID、名称、SKU 与规格数量。 | [GoodsBench.java](java/GoodsBench.java) · [goods.csv](results/goods.csv) |
| 单键失效和竞态 | 对同一键清缓存，所有任务过同一启动门。延时在商品仓储查完后注入。改价测试直接提交数据库、调用失效接口，未通过 Outbox 投递。检查随后读取的价格，原来已在执行的请求仍可能返回旧价。 | [stale.csv](results/stale.csv) |
| 库存 | 通过 Spring 直接调用 InventoryApplicationService 和实际 MyBatis 仓储。预热 1,000 次，单 SKU 与分散 SKU 交替测量。争抢、重试、取消各独立执行一次。竞争测试 16 个工作任务，每对同步起跑，再查数据库并重放迟到请求。 | [InventoryBench.java](java/InventoryBench.java) · [inventory.csv](results/inventory.csv) · [stock.csv](results/stock.csv) · [races.csv](results/races.csv) · [原有集成测试](results/inventory-tests.txt) |
| 网关 | 真实 HTTP 长连接、Go 路由编译与处理器、真实 Redis。每条路径预热 1 秒，8/48 并发，各 3 × 4 秒。HTTP 上游是压测端中的本机回显服务。100 个预置用户，吞吐测试限流阈值设高，独立校验 1 秒内前 10 次通过、第 11 次返回 429。 | [网关夹具](gateway/server_test.go) · [发压器](gateway/load.go) · [gateway.csv](results/gateway.csv) |
| 跨语言 | 试验接口接收实际 ProductDetailRequestDTO，经 Hessian2 传输。echo 校验参数，snapshot 多读一次 RedisProductDetailCache 并检查 ID 和 SKU 数，均返回含 ID 的短字符串，客户端逐请求核对 HTTP 状态与内容。 | [GoodsProvider.java](java/GoodsProvider.java) · [延长测量与代理对照](results/extra/gateway.csv) · [实验覆盖](gateway/build.sh) |

Java 采用固定数量虚拟线程，Go 采用固定数量 goroutine。各任务发送请求并等待完成后才发下一次。延迟为完成一次操作的单调时钟耗时，按最近秩计算分位数，报告中各指标独立取多轮中位数。闭环模型会在服务变慢时降低发送频率，无法据此推算固定流量涌入时的排队延迟。全程未对生产服务或真实用户数据发压。

CSV 的 `loads` 是商品仓储调用数，一次仓储加载可能执行多条 SQL。`wait_ms` 是专用 MySQL 实例所有行锁等待的累计毫秒数，可能超过墙钟时间。`-1` 表示未采集或不适用，例如死锁次数。进程 CPU 以使用的逻辑核数折算，Go 内存按网关进程 TotalAlloc 差值计，不包括 Java、数据库、压测端。pprof 的 [CPU](results/cpu.txt)、[累计分配](results/alloc.txt)、[存活堆采样](results/heap.txt) 覆盖整个网关测试进程，包括预热和不同模式。

## 边界和运行记录

- 本次只启动压测需要的进程。未部署 12 个完整服务，未测完整下单、跨服务 TCC 恢复、MQ 投递、Nacos 动态发现、TLS 或可观测性导出。库存测试只验证库存参与方的处理。
- 网关以测试清单调用真实路由编译器，固定单个 Dubbo 目标地址。Dubbo-go 3.3.2 在初始化静态目录时记录了 `No routerFactory exists`，SDK 随后直接设置可用的 Invoker。请求确实到达 Java 服务且逐条通过验证。此处不能推断 SDK 动态集群路由的行为。
- 预跑发现 Dubbo 会自动选择非回环监听地址，已停掉预跑。正式轮次把服务绑定至解析为本机的 `localhost.`，并检查启动日志。额外对照结束后，先前启动的外层脚本因执行中更新了脚本文件而出现退出解析错误。已核对 Java Provider 测试通过、Go 驱动通过、全部 14 行对照数据和采样完整，并调整脚本以传播后续退出错误。

