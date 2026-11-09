# Goods 六模块编排与 Spring Boot 打包扫描小记

## 一、为什么一个 Goods 服务还要拆成六个 Maven 子模块

一开始很容易产生一个疑问：

```text
Goods 本来就是一个微服务，
为什么不把所有代码直接放进一个 Spring Boot 项目？
```

从部署角度看，确实可以。

无论拆成几个源码模块，Goods 最后都只会启动一个进程，对外仍然只是一个微服务。

但六模块划分主要不是为部署服务的，而是为编码阶段服务的。

如果所有代码都放在同一个 Maven 模块中，那么 Java 只能看到：

```text
这些类都在同一个工程里，可以互相 import。
```

此时很容易逐渐出现：

```text
Domain 直接依赖 MyBatis Mapper
Application 直接操作数据库 PO
Trigger 直接编排领域对象
Infrastructure 反过来承载业务规则
其他服务直接依赖 Goods 的内部实现类
```

包名规范只能提醒开发者不要这样做，却无法真正阻止错误依赖。

把 Goods 拆成六个 Maven 子模块以后，`pom.xml` 会形成真实的编译边界：

```text
没有声明依赖
→ 编译器就看不到对方的类
→ 错误职责无法轻易跨层
```

因此，这套结构的核心目的可以概括为：

> 在编码时用 Maven 依赖做硬隔离，防止不同层的职责逐渐模糊。

---

## 二、六模块划分不是为了启动六个进程

六个 Maven 子模块并不等于六个微服务。

它们之间的关系是：

```text
一个 Goods 微服务
└── 六个源码与编译模块
```

最终运行时仍然只有：

```text
一个 JVM
一个 Spring ApplicationContext
一个 Goods 进程
一个对外服务实例
```

所以六模块解决的是：

```text
代码职责与依赖方向
```

而不是：

```text
运行时进程拆分
```

---

## 三、src/main/java 和 src/main/resources 只是 Maven 源码约定

开发时看到的是：

```text
src/main/java
src/main/resources
```

它们只是 Maven 用来识别不同源码类型的目录。

### 4.1 Java 源码

例如：

```text
src/main/java/
└── com/github/chenzm77/goods/trigger/Application.java
```

编译以后变成：

```text
com/github/chenzm77/goods/trigger/Application.class
```

`src/main/java` 这一层不会进入最终路径。

### 4.2 资源文件

例如：

```text
src/main/resources/
└── mybatis/mapper/SpuMapper.xml
```

打包以后变成：

```text
mybatis/mapper/SpuMapper.xml
```

`src/main/resources` 这一层同样不会进入最终路径。

因此下面的配置：

```yaml
mybatis:
  mapper-locations: classpath*:/mybatis/mapper/**/*.xml
```

是从运行时 Classpath 根目录开始寻找：

```text
mybatis/mapper/**/*.xml
```

而不是从项目根目录寻找 `src/main/resources`。

---

## 五、Goods 最终打的是哪个 JAR

Goods 最终部署的是：

```text
group-buy-market-goods-trigger-1.0-SNAPSHOT.jar
```

因为 Spring Boot Maven Plugin 配置在 Trigger 模块中。

Trigger 直接或间接依赖：

```text
API
Types
Domain
Application
Infrastructure
以及 Spring Boot、MyBatis、Dubbo、RocketMQ 等第三方库
```

Spring Boot 在 `package` 阶段会把 Trigger 的普通 JAR 重新包装成一个可执行 Fat JAR。

---

## 六、Fat JAR 内部到底长什么样

Goods 实际打包后的核心结构是：

```text
group-buy-market-goods-trigger-1.0-SNAPSHOT.jar
├── META-INF/
│   └── MANIFEST.MF
├── BOOT-INF/
│   ├── classes/
│   │   ├── com/github/chenzm77/goods/trigger/Application.class
│   │   ├── com/github/chenzm77/goods/trigger/**
│   │   ├── application.yml
│   │   └── logback-spring.xml
│   └── lib/
│       ├── group-buy-market-goods-api-1.0-SNAPSHOT.jar
│       ├── group-buy-market-goods-types-1.0-SNAPSHOT.jar
│       ├── group-buy-market-goods-domain-1.0-SNAPSHOT.jar
│       ├── group-buy-market-goods-app-1.0-SNAPSHOT.jar
│       ├── group-buy-market-goods-infrastructure-1.0-SNAPSHOT.jar
│       └── 第三方依赖 JAR
└── Spring Boot Loader
```

这里有一个关键点：

```text
Trigger 自己的类
→ 放在 BOOT-INF/classes

其他五个子模块
→ 仍然以独立依赖 JAR 的形式放在 BOOT-INF/lib
```

它们没有在物理文件上被彻底揉成一个目录。

Maven 中的依赖关系在打包后仍然存在，只是由 Spring Boot Loader 在运行时统一加载。

例如 Infrastructure 子 JAR 内部仍然是：

```text
group-buy-market-goods-infrastructure-1.0-SNAPSHOT.jar
├── com/github/chenzm77/goods/infrastructure/
│   ├── adapter/**
│   ├── config/GoodsSentinelConfiguration.class
│   └── dao/
│       ├── mapper/*.class
│       └── po/*.class
└── mybatis/mapper/*.xml
```

App 子 JAR 内部则包含应用服务、消息模型和功能配置类：

```text
group-buy-market-goods-app-1.0-SNAPSHOT.jar
└── com/github/chenzm77/goods/app/**
```

启动类以及 `application.yml`、`logback-spring.xml` 统一放在 Trigger 中，与最终装配和打包职责保持一致。

### 6.1 为什么启动 Trigger JAR 就能找到 Application

当前 `Application.class` 位于 Trigger 自己的 `BOOT-INF/classes` 中。

执行 `java -jar group-buy-market-goods-trigger-1.0-SNAPSHOT.jar` 时，真正的入口在打包阶段就已经确定了，无需先扫描 `@SpringBootApplication` 才能定位它。

Trigger 的 `pom.xml` 配置了：

```xml
<plugin>
  <groupId>org.springframework.boot</groupId>
  <artifactId>spring-boot-maven-plugin</artifactId>
  <configuration>
    <mainClass>com.github.chenzm77.goods.trigger.Application</mainClass>
    <layout>JAR</layout>
  </configuration>
</plugin>
```

这段配置明确告诉 Spring Boot Maven Plugin：

```text
当前微服务真正的业务启动类
= com.github.chenzm77.goods.trigger.Application
```

插件在重新包装 Trigger JAR 时，会把这个信息写入：

```text
META-INF/MANIFEST.MF
```

Goods 实际生成的 Manifest 中包含：

```text
Main-Class: org.springframework.boot.loader.launch.JarLauncher
Start-Class: com.github.chenzm77.goods.trigger.Application
```

这两个入口各自负责不同的事情：

```text
Main-Class
→ java -jar 最先启动的类
→ 它不是业务 Application，而是 Spring Boot 的 JarLauncher

Start-Class
→ JarLauncher 接下来真正调用的业务启动类
→ 它就是 Trigger 中的 Application
```

所以完整启动链是：

```text
java -jar group-buy-market-goods-trigger-1.0-SNAPSHOT.jar
→ Java 读取 META-INF/MANIFEST.MF
→ 根据 Main-Class 启动 JarLauncher
→ JarLauncher 将 BOOT-INF/classes 和 BOOT-INF/lib/*.jar 加入 Classpath
→ 根据 Start-Class 找到 com.github.chenzm77.goods.trigger.Application
→ 调用 Application.main()
→ Spring Boot 开始创建 ApplicationContext
```

当前结构中需要满足：

```text
Application.class 位于 BOOT-INF/classes
所需依赖 JAR 已经被装入 BOOT-INF/lib
Trigger POM 正确指定 mainClass
Manifest 正确记录 Start-Class
```

JarLauncher 就能在统一 Classpath 中精确加载它。

最终可以把这一点概括成：

> Trigger POM 在打包时告诉插件 Application 是谁，Manifest 把这个答案保存进最终 JAR，JarLauncher 在运行时按照这个答案启动 Application。

---

## 七、为什么不同子模块仍然统一使用 Goods 根包

六个模块虽然物理上是六个 Maven 工程，但 Java 包统一使用：

```text
com.github.chenzm77.goods.api
com.github.chenzm77.goods.types
com.github.chenzm77.goods.domain
com.github.chenzm77.goods.app
com.github.chenzm77.goods.infrastructure
com.github.chenzm77.goods.trigger
```

这会形成一个共同的服务根包：

```text
com.github.chenzm77.goods
```

这个设计有两个作用。

第一，Java 命名空间能够直接表达：

```text
这些类虽然来自不同 Maven 子模块，
但都属于 Goods 微服务。
```

第二，Spring 可以通过扫描共同根包，一次发现 Goods 所有层中的 Bean。

所以 Maven 模块和 Java 包分别承担不同职责：

```text
Maven 模块
→ 控制编译依赖和职责硬隔离

Java 包
→ 组织运行时类命名空间和 Spring 扫描边界
```

---

## 八、@SpringBootApplication 默认扫描什么

假设启动类位于：

```java
package com.github.chenzm77.goods.trigger;

@SpringBootApplication
public class Application {
}
```

`@SpringBootApplication` 中包含组件扫描能力。

默认扫描范围是：

```text
启动类所在包
+ 这个包下面的所有子包
```

因此默认只扫描：

```text
com.github.chenzm77.goods.trigger
com.github.chenzm77.goods.trigger.rpc
com.github.chenzm77.goods.trigger.mq
com.github.chenzm77.goods.trigger.job
```

它不会向上寻找父包，也不会自动扫描平级包：

```text
com.github.chenzm77.goods.app
com.github.chenzm77.goods.domain
com.github.chenzm77.goods.infrastructure
```

需要特别注意：

> Spring 的组件扫描由包名决定，不由 Maven 模块名决定。

---

## 九、显式指定 Goods 根包后会扫描什么

当前 Goods 使用：

```java
@SpringBootApplication(
    scanBasePackages = "com.github.chenzm77.goods"
)
@EnableDubbo(scanBasePackages = "com.github.chenzm77.goods.trigger.rpc")
@MapperScan("com.github.chenzm77.goods.infrastructure.dao.mapper")
public class Application {
}
```

启动类集中声明 Spring 组件、Dubbo 服务和 MyBatis Mapper 的扫描范围。其中 `@MapperScan` 负责注册 Mapper 接口对应的代理 Bean。

这时 Spring 会在整个运行时 Classpath 中寻找：

```text
com/github/chenzm77/goods/**
```

因此它能够发现：

```text
Trigger JAR 中的 trigger Bean
App JAR 中的 app Bean
Domain JAR 中的 domain Bean
Infrastructure JAR 中的 infrastructure Bean
```

即使这些类位于不同的嵌套 JAR，只要：

```text
它们已经进入运行时 Classpath
并且包名位于 com.github.chenzm77.goods 下面
```

就属于组件扫描范围。

它不会因此扫描其他服务：

```text
com.github.chenzm77.order
com.github.chenzm77.payment
com.github.chenzm77.marketing
```

因为这些包不在 Goods 根包下面。

所以更准确的说法不是：

```text
Spring 会把所有依赖 JAR 全部扫描一遍。
```

而是：

```text
Spring 会在整个 Classpath 中，
扫描指定包名范围内的类。
```

Classpath 决定它能去哪些 JAR 找类，包名决定它应该找哪些类。

---

## 十、最终形成的认知闭环

Goods 六模块从源码到运行时，可以压缩成下面这条链：

```text
编码阶段
→ 用六个 Maven 模块划分职责
→ 用 pom 依赖限制跨层访问
→ 让错误依赖在编译期暴露

编译阶段
→ src/main/java 编译为包路径下的 class
→ src/main/resources 复制为 Classpath 资源
→ 源码目录本身不进入最终路径

打包阶段
→ Trigger 生成最终可执行 Fat JAR
→ Trigger 自身进入 BOOT-INF/classes
→ 其他分层模块作为依赖 JAR 进入 BOOT-INF/lib

启动阶段
→ Java 读取 Manifest 并启动 Main-Class 指定的 JarLauncher
→ JarLauncher 建立统一运行时 Classpath
→ 根据 Start-Class 加载 Trigger 模块中的 Application
→ Spring 按 com.github.chenzm77.goods 扫描所有 Goods 分层模块
→ 所有层最终进入同一个 ApplicationContext 和 JVM 进程
```

所以这套设计并不矛盾：

```text
源码阶段故意拆开
是为了限制职责和依赖。

运行阶段重新组合
是为了形成一个完整的微服务进程。
```

最后可以把它概括为一句话：

> 六模块解决的是编码时如何不写乱，Trigger Fat JAR 解决的是部署时如何作为一个完整服务运行。
