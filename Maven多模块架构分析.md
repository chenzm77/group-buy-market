# Maven 多模块微服务架构分析

## 一、你理解对的部分

你对 GAV 坐标和本地仓库的理解完全正确。每个子模块（`-types`、`-api`、`-domain`、`-infrastructure`、`-app`、`-trigger`）在 `mvn install` 后都会打入本地仓库（`~/.m2/repository`），从而被其他微服务通过 `<dependency>` 坐标引用。

```
group-buy-market-order-api       → 被 order、inventory、payment 等服务引用
group-buy-market-order-types     → 被 order-api 引用，也可能被外部引用
group-buy-market-order-domain    → 只被 order-infrastructure、order-app 引用
group-buy-market-order-infrastructure → 只被 order-trigger 引用（启动时汇集）
group-buy-market-order-app       → 只被 order-trigger 引用
group-buy-market-order-trigger   → 最终部署包
```

## 二、为什么拆成 6 个子模块

### 2.1 编译期隔离（核心价值）

如果不拆模块，所有 Java 类在同一个 classpath 里，app 层可以直接 `import` 基础设施层的 `RedisService`。**代码规范靠 Code Review 保证，但编译器不会拦住你。**

Maven 多模块通过编译期依赖方向强制执行分层：

```
trigger ──→ app ──→ domain ←── infrastructure
  │          │        │              │
  └──────── api ── types ────────────┘
```

- `domain` 的 `pom.xml` 不依赖 `infrastructure` → 你在 domain 里写 `@Transactional` 编译器直接报红
- `app` 的 `pom.xml` 不依赖 `infrastructure` → 你在 app 里直连 `RedisService` 编译器直接报红
- `trigger` 的 `pom.xml` 不依赖 `domain` → 你在 trigger 里直接调 `OrderRepository` 编译器直接报红

**这比任何 Code Review 规则都可靠。**

### 2.2 API 模块独立发布与消费

`-api` 模块只包含接口定义和 DTO，不依赖任何内部实现。其他服务（如 order 调 inventory）只需引入 `inventory-api` 的 jar：

```xml
<!-- order-infrastructure/pom.xml -->
<dependency>
    <groupId>com.github.chenzm77</groupId>
    <artifactId>group-buy-market-inventory-api</artifactId>
    <version>1.0-SNAPSHOT</version>
</dependency>
```

如果 inventory 整体是一个 fat jar，order 引入它会拖进来 inventory 的全部 Spring Bean、MyBatis、Redis 配置。**只引 api 模块就只拿到接口和 DTO 的 class 文件。**

### 2.3 非独立部署服务（tools / common / shared）

如果有人把多个服务共享的工具放在一个 `common` 包里，这就是另一个需要独立发布的子模块。你的 `-types` 就在做这件事——但不是跨服务共享的，`group-buy-market-order-types` 和 `group-buy-market-inventory-types` 是两个独立的 artifact。

## 三、你真正的困惑：trigger 部署 vs app 启动类

### 3.1 当前状态

```
group-buy-market-order-trigger/pom.xml:
  spring-boot-maven-plugin → <mainClass>com.github.chenzm77.order.app.Application</mainClass>

group-buy-market-order-app:
  Application.java (@SpringBootApplication)
```

- **Spring Boot 启动类**放在 `app` 模块里
- **spring-boot-maven-plugin**配置在 `trigger` 模块里
- **触发 `mvn package`** 的也是 `trigger`（或父 POM 聚合），打出的 fat jar 是 `group-buy-market-order-trigger.jar`

### 3.2 为什么这样做是可行的

Spring Boot 的 fat jar 是 **trigger 模块的 jar 包内嵌了 app、domain、infrastructure、api、types 五个依赖的 class 文件**。

`spring-boot-maven-plugin` 做的事情：

```text
1. 编译 trigger 模块自身的 Java 代码
2. 把 app.jar（含 Application.java 的 class）解压塞进 fat jar 的 BOOT-INF/lib/
3. 把 domain.jar、infrastructure.jar、api.jar、types.jar 同样塞进去
4. 把外部依赖（Dubbo、RocketMQ、MyBatis 等）也塞进去
5. 生成 BOOT-INF/classes/ 包含 trigger 自己的类
6. 生成 MANIFEST.MF，指定 Main-Class 为 Spring Boot 的 JarLauncher，Start-Class 为 Application
```

运行时类路径 = trigger 的 classpath + 所有被塞进去的 jar。`Application.class` 虽然在 app.jar 里，但它在运行时 classpath 中，`JarLauncher` 能找到它。

**所以："启动类在 app，插件配置在 trigger"是完全可以工作的。**

### 3.3 但这不是最自然的设计

从"直觉"上讲，启动类和打包插件应该在同一个模块。你之所以感觉别扭，是因为你现在的做法把"谁是 Spring Boot 的启动者"拆到了两个地方。

两种"更自然"的变体：

#### 变体 A：启动类放在 trigger（推荐）

```
trigger/
├── pom.xml          ← spring-boot-maven-plugin
└── Application.java ← @SpringBootApplication
```

**逻辑**：谁打包谁就有 main。trigger 是入口，trigger 就有启动类。

**缺点**：trigger 需要 `scanBasePackages = "com.xxx"` 扫到 app 层的 Bean——现在也是这么做的，没区别。

#### 变体 B：启动类和插件都放在 app

```
app/
├── pom.xml          ← spring-boot-maven-plugin
└── Application.java ← @SpringBootApplication
```

**逻辑**：app 是部署单元。trigger 变成"空壳"，最终 fat jar 叫 `-app.jar`。

**缺点**：app 模块要依赖 infrastructure（因为启动时 Bean 需要 MyBatis/Redis/RocketMQ），打破了"app 不依赖 infra"的编译期约束。

### 3.4 你现在的做法有实际意义

你的做法（启动类在 app，插件在 trigger）有一个微妙的好处：

**trigger 是一个纯粹的"薄壳"**——它只有 RPC 实现和 MQ Consumer。它不写业务代码，只做协议转发。当你想换一种协议暴露服务（比如加一个 HTTP Controller 或者 gRPC 入口），你只需要改 trigger 模块。app 完全不受影响。

而且 trigger 的职责在编译期就是明确的：**它依赖 app，不依赖 domain。** 如果你把启动类放 trigger，这个约束同样成立。两个方案在这个层面等价。

## 四、运行时全景图

```
                    ┌─────────────────────────┐
                    │   group-buy-market-      │
                    │   order-trigger.jar      │
                    │   (fat jar)              │
                    │                         │
                    │  BOOT-INF/classes/       │
                    │    trigger/rpc/          │
                    │    trigger/mq/           │
                    │                         │
                    │  BOOT-INF/lib/           │
                    │    order-app.jar         │
                    │    order-domain.jar      │
                    │    order-infra.jar       │
                    │    order-api.jar         │
                    │    order-types.jar       │
                    │    dubbo.jar             │
                    │    rocketmq.jar          │
                    │    mybatis.jar           │
                    │    ...                   │
                    └─────────────────────────┘
                     ↑
              java -jar order-trigger.jar
                     ↑
         JarLauncher → Start-Class: Application
                     ↑
         @SpringBootApplication(scanBasePackages="com.github.chenzm77.order")
```

JVM 运行时，所有模块的 class 都在同一个 classpath 下。Maven 的分模块隔离只在**编译期**起作用，运行时全部合并了。这是刻意为之——编译期隔离保证你不写出违规依赖，运行时合并保证 Spring IoC 能扫到所有模块的 `@Service`、`@Component`。

## 五、结论

| 问题 | 答案 |
|------|------|
| 多模块有意义吗？ | **有。**编译期隔离 > Code Review 规则。 |
| api 单独拆出来对吗？ | **对。**其他服务只引 api jar，不带 Spring 全家桶。 |
| 启动类放 app 对吗？ | **可行，但不是最自然的。**推荐移到 trigger 或保持现状均可，都能正常工作。 |
| 部署的是 trigger 吗？ | **是。**trigger 依赖了所有模块，fat jar 包含全部 class。 |
| 最终几个 jar 部署？ | **一个**——`group-buy-market-order-trigger.jar`。每个微服务最终只有一个可运行 fat jar。 |
| 父 POM `mvn package` 有意义吗？ | **有。**它会按依赖顺序编译所有子模块并各自打包。打出来的 6 个 jar 里只有 trigger 的 jar 是可运行的，其他 5 个是"库 jar"（供本服务 trigger 引用或其他服务引用 api）。 |

## 六、如果你想把启动类移到 trigger（可选优化）

只需两步：

```
1. 把 Application.java 从 app 模块移到 trigger 模块
2. 触发器的 spring-boot-maven-plugin 的 <mainClass> 改成 trigger 包路径
```

其余一切不变——`scanBasePackages` 仍然能扫描到 app/domain/infrastructure，因为 JarLauncher 启动时它们都在 classpath 里。

**移不移都不影响功能。** 这纯粹是"源码组织美观度"的问题。