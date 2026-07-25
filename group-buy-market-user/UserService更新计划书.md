# UserService 更新计划书

## 1. 文档目的

本文档根据 `用户服务修改意见.md` 中提出的审查意见，结合当前 `group-buy-market-user` 服务的实际代码状态，对每一项意见进行合理性评判，并形成后续 UserService 的更新计划。

本计划书只描述更新方案，不直接修改现有 UserService 代码。

---

## 2. 当前 UserService 现状概览

当前 `group-buy-market-user` 采用六模块结构：

```text
group-buy-market-user/
├── group-buy-market-user-api
├── group-buy-market-user-types
├── group-buy-market-user-domain
├── group-buy-market-user-infrastructure
├── group-buy-market-user-app
└── group-buy-market-user-trigger
```

整体结构符合当前项目 DDD 分层方向，但在 RPC 契约、异常治理、配置治理、用户创建语义等方面存在不一致或待完善点。

当前主要接口集中在：

```text
group-buy-market-user-api/src/main/java/com/github/chenzm77/user/api/IUserService.java
```

当前 `IUserService` 存在返回值风格不统一的问题：

```java
UserResponseDTO queryUserById(Long userId);
UserResponseDTO queryUserByPhone(String phone);
UserResponseDTO createUserByPhone(String phone);
Response<Void> updateProfile(Long userId, UpdateProfileRequestDTO request);
Response<List<AddressResponseDTO>> listAddresses(Long userId);
```

也就是说，一部分 RPC 方法直接返回 DTO，一部分返回 `Response<T>`。

---

## 3. 对修改意见的逐项评判

### 3.1 关于 Dubbo RPC 方法是否应该返回 `Response<T>`

#### 用户意见

用户认为：

- `Response<XXXDTO>` 不应该作为 DubboService 的返回值。
- `Response<XXXDTO>` 是 API 网关最终返回 HTTP 响应体时使用的结构。
- Dubbo RPC 方法应该直接返回 DTO。
- 业务异常通过 `AppException` 抛出，由 Dubbo 链路向上传递，最终由 API 网关捕获并转换成 HTTP 响应。

#### 当前代码现状

当前 UserService RPC 返回值不统一：

- `queryUserById`：直接返回 `UserResponseDTO`
- `queryUserByPhone`：直接返回 `UserResponseDTO`
- `createUserByPhone`：直接返回 `UserResponseDTO`
- `updateProfile`：返回 `Response<Void>`
- `listAddresses`：返回 `Response<List<AddressResponseDTO>>`
- `addAddress`：返回 `Response<AddressResponseDTO>`
- `batchQueryUsers`：返回 `Response<List<UserResponseDTO>>`

#### 评判结论

这个意见**方向上是合理的，而且适合当前项目后续引入 API 网关后的整体架构**。

原因如下：

1. 当前项目未来会有 API 网关，HTTP 响应体应由网关统一构建。
2. Dubbo RPC 是服务间调用契约，不一定需要承载 HTTP 响应语义。
3. 如果所有 RPC 都返回 `Response<T>`，会导致内部调用方到处拆 `code/msg/data`，污染业务调用体验。
4. 使用 `AppException` 表达业务异常，可以让 RPC 方法语义更接近普通 Java 方法调用。
5. 最终 HTTP 状态码、业务 code、msg 的组合更适合在网关层统一处理。

但是这里需要补充一个关键前提：

> 如果决定让 RPC 方法直接返回 DTO，就必须配套建设统一异常传播、异常包装、异常到 HTTP 响应映射这几套机制。

否则从 `Response<T>` 切到直接 DTO 后，异常链路会变得不可控。

#### 计划建议

建议 UserService 后续统一改为：

```java
UserResponseDTO getProfile(Long userId);
UserResponseDTO queryUserById(Long userId);
UserResponseDTO queryUserByPhone(String phone);
UserResponseDTO createUserByPhone(String phone);
void updateProfile(Long userId, UpdateProfileRequestDTO request);
List<AddressResponseDTO> listAddresses(Long userId);
AddressResponseDTO addAddress(Long userId, AddAddressRequestDTO request);
void updateAddress(Long userId, Long addressId, UpdateAddressRequestDTO request);
void deleteAddress(Long userId, Long addressId);
void setDefaultAddress(Long userId, Long addressId);
List<UserResponseDTO> batchQueryUsers(List<Long> userIds);
```

并移除 `user-api` 中面向 RPC 契约的 `Response<T>` 返回方式。

---

### 3.2 关于统一异常处理和 Dubbo Filter

#### 用户意见

用户认为：

- 业务异常使用 `AppException`。
- 系统异常如果不处理，会作为普通 `Exception` 一路传到网关，不利于统一处理。
- 应通过 Dubbo SPI 定义 Filter，将非 `AppException` 的异常统一包装成 `AppException`。
- 按异常类型映射不同系统错误码，例如：
  - 数据库超时：501
  - RPC 超时：502
  - 数据库连接问题：503
  - 未知系统异常：500

#### 当前代码现状

当前 `AppException` 已存在：

```java
public class AppException extends RuntimeException {
    private final String code;

    public AppException(String code, String message) {
        super(message);
        this.code = code;
    }

    public AppException(String message) {
        super(message);
        this.code = "9999";
    }
}
```

当前 `ResponseCode` 主要包含业务码：

```java
SUCCESS("0000", "成功"),
UNKNOWN_ERROR("9999", "未知错误"),
PARAM_ERROR("0001", "参数错误"),
USER_NOT_FOUND("1001", "用户不存在"),
ADDRESS_NOT_FOUND("2001", "地址不存在"),
...
```

目前还没有面向系统异常的统一错误码分层，也没有 Dubbo Filter。

#### 评判结论

这个意见**合理，但不建议只在 user-service 单独做成孤岛能力**。

原因如下：

1. 异常处理是全局治理问题，不应该只在 UserService 单独定义一套。
2. 如果只有 UserService 包装系统异常，而其他服务不包装，网关仍然需要处理多种异常形态。
3. Dubbo Filter 是合适方向，但应该作为全项目统一基础能力设计。
4. 系统异常到 `AppException` 的包装要谨慎，不能吞掉原始异常堆栈；日志中必须保留原始异常。
5. 对于唯一键冲突这类异常，不能全部简单归类为系统异常，部分场景应转换为明确业务异常。

#### 计划建议

UserService 层面先做以下规划：

1. 扩展 `ResponseCode`，增加系统异常码：

```text
SYSTEM_ERROR("500", "系统异常")
DB_QUERY_TIMEOUT("501", "数据库查询超时")
RPC_TIMEOUT("502", "依赖服务响应超时")
DB_CONNECTION_BUSY("503", "数据库连接繁忙，请稍后重试")
DUPLICATE_KEY("409", "数据已存在")
```

2. 新增 Dubbo Provider Filter 规划：

```text
UserServiceExceptionFilter
```

职责：

```text
- AppException：原样透出
- DuplicateKeyException：按场景转换或兜底转为 DUPLICATE_KEY
- QueryTimeoutException：转换为 DB_QUERY_TIMEOUT
- RpcException：转换为 RPC_TIMEOUT
- 数据库连接类异常：转换为 DB_CONNECTION_BUSY
- 其他 Exception：转换为 SYSTEM_ERROR
```

3. Filter 必须记录原始异常日志。

4. 后续更建议抽成全项目公共组件，而不是每个服务复制一份

---

### 3.3 关于 RedissonClient 自动装配与 `RedisClientConfig`

#### 用户意见

用户认为：

- `redisson-spring-boot-starter` 已经可以提供 `RedissonClient` 自动装配。
- 当前 `app/config/RedisClientConfig` 可能不需要。
- 配置文件里写配置即可。

#### 当前代码现状

当前存在：

```text
group-buy-market-user-app/src/main/java/com/github/chenzm77/user/app/config/RedisClientConfig.java
```

它手动读取：

```text
spring.redis.host
spring.redis.port
spring.redis.password
spring.redis.database
```

并手动构造：

```java
@Bean
public RedissonClient redissonClient() {
    Config config = new Config();
    config.useSingleServer()
            .setAddress("redis://" + host + ":" + port)
            .setPassword(password.isEmpty() ? null : password)
            .setDatabase(database);
    return Redisson.create(config);
}
```

#### 评判结论

这个意见**基本合理**。

如果项目已经引入：

```text
redisson-spring-boot-starter
```

那么可以优先使用 starter 的自动配置能力，减少手写配置代码。

但需要注意：

1. Redisson 的 starter 默认识别的配置结构未必就是 `spring.redis.*`。
2. 需要确认当前依赖版本对应的配置格式。
3. 如果继续使用 `spring.redis.*`，可能仍然需要手动桥接。
4. 如果未来统一 Nacos 配置，推荐使用标准 Redisson 配置项，避免自定义配置类。

#### 计划建议

后续更新方向：

1. 检查 `redisson-spring-boot-starter` 当前版本支持的配置格式。
2. 优先删除 `RedisClientConfig`。
3. 在 `application-dev.yml` 中改用 starter 原生配置。

---

### 3.5 关于默认头像 URL 配置

#### 用户意见

用户认为：

- `UserEntity.initNewUser()` 应该设置默认头像 URL。
- 默认头像 URL 应作为 user-service 配置项。
- 未来可由 Nacos 按 Group/DataId 管理配置。
- 当前阶段先不引入 Nacos，后续统一配置时再处理。

#### 当前代码现状

当前 `UserEntity.initNewUser()` 中：

```java
this.avatar = "";
```

没有默认头像 URL。

#### 评判结论

这个意见**合理，但具体实现要注意 DDD 边界**。

默认头像 URL 本质是配置，不应该硬编码在 `UserEntity` 中。

但也不建议让 domain 直接读取 Spring 配置。更合理的方式是：

```text
app 层读取 UserProfileProperties.defaultAvatarUrl
  → 创建用户时传入 domain
  → domain 使用传入值初始化 UserEntity
```

也就是说，领域模型可以有默认头像字段，但配置读取不应发生在领域层。

#### 计划建议

建议新增配置：

```yaml
user:
  profile:
    default-avatar-url: https://static.group-buy-market.com/default-avatar.png
```

新增配置类：

```text
UserProfileProperties
```

调整初始化方式：

```java
user.initNewUser(defaultAvatarUrl);
```

不建议让 `UserEntity` 自己读取配置。

---

### 3.6 关于 `createUserByPhone` 并发唯一键冲突如何处理

#### 用户意见

用户指出：

- 两个并发请求可能同时查询不到用户。
- 两个请求都执行 `saveUser`。
- 数据库唯一索引最终会阻止重复创建。
- 但其中一个请求会抛 JDBC 唯一键冲突异常。
- 不确定如何包装这类异常，因为唯一键冲突可能出现在多个地方。

#### 当前代码现状

当前 `createUserByPhone` 是先查后插：

```java
UserEntity exists = userRepository.queryUserByPhone(phone);
if (exists != null) {
    return exists;
}
userRepository.saveUser(user);
```

该实现确实存在并发窗口。

#### 评判结论

这个问题判断**非常准确**。

这是典型的“先查后插”并发问题。数据库唯一索引是最终正确性保障，但业务层需要把唯一键冲突转换为可理解的业务异常。

这里不建议简单在全局 Filter 中把所有 `DuplicateKeyException` 都转换为同一个业务异常，因为不同唯一键冲突有不同语义：

```text
uk_user_phone      → 用户手机号已存在
uk_order_request   → 下单请求已处理
uk_refund_order    → 该订单已申请退单
```

因此唯一键冲突处理应该分两层：

#### 第一层：业务场景内主动捕获

在明确知道唯一键含义的地方捕获，并转换为明确业务异常。

例如在创建用户场景：

```text
DuplicateKeyException → USER_ALREADY_EXISTS
```

#### 第二层：全局 Filter 兜底

如果某些唯一键冲突没有被业务场景捕获，则统一兜底为：

```text
DUPLICATE_KEY / 数据已存在
```

但这只是兜底，不应该替代业务场景内的精确处理。

#### 计划建议

建议更新 `createUserByPhone`：

```text
1. 查询 phone 是否存在
2. 存在则抛 USER_ALREADY_EXISTS
3. 不存在则构造用户
4. saveUser 时捕获 DuplicateKeyException
5. 捕获后再次查询 phone
6. 如果查到用户，抛 USER_ALREADY_EXISTS 或按接口语义返回已存在用户
7. 如果仍查不到，抛 SYSTEM_ERROR
```

如果接口语义是严格创建，则并发冲突最终也应返回：

```text
USER_ALREADY_EXISTS
```

---

## 4. 推荐更新优先级

### P0：统一 RPC 返回值规范

目标：

```text
UserService RPC 方法全部直接返回 DTO / void / List<DTO>
不再返回 Response<T>
```

涉及：

- `user-api/IUserService.java`
- `user-trigger/UserServiceRpc.java`
- 依赖 UserService 的其他服务适配代码

注意：这是破坏性接口变更，必须同步调整调用方。

---

### P0：统一异常码与 `AppException`

目标：

```text
业务异常统一 AppException
系统异常规划统一包装
```

涉及：

- `user-types/ResponseCode.java`
- `user-types/AppException.java`
- Dubbo Filter 规划

建议新增错误码：

```text
SYSTEM_ERROR("500", "系统异常")
DB_QUERY_TIMEOUT("501", "数据库查询超时")
RPC_TIMEOUT("502", "依赖服务响应超时")
DB_CONNECTION_BUSY("503", "数据库连接繁忙，请稍后重试")
USER_ALREADY_EXISTS("1003", "用户已存在")
DUPLICATE_KEY("409", "数据已存在")
```

### P1：默认头像配置化

目标：

```text
新用户初始化时使用配置化默认头像 URL
```

计划配置：

```yaml
user:
  profile:
    default-avatar-url: https://static.group-buy-market.com/default-avatar.png
```

计划类：

```text
UserProfileProperties
```

计划领域方法：

```java
initNewUser(String defaultAvatarUrl)
```

---

### P2：Redisson 配置收口

目标：

```text
优先使用 redisson-spring-boot-starter 自动装配
```

计划：

1. 确认当前 Redisson starter 支持的配置格式。
2. 改造 `application-dev.yml`。
3. 删除或迁移 `RedisClientConfig`。
4. 后续接入 Nacos 时统一配置结构。

---

## 5. 建议后的 UserService RPC 契约草案

```java
public interface IUserService {

    UserResponseDTO getProfile(Long userId);

    UserResponseDTO queryUserById(Long userId);

    UserResponseDTO queryUserByPhone(String phone);

    UserResponseDTO createUserByPhone(String phone);

    void updateProfile(Long userId, UpdateProfileRequestDTO request);

    List<AddressResponseDTO> listAddresses(Long userId);

    AddressResponseDTO addAddress(Long userId, AddAddressRequestDTO request);

    void updateAddress(Long userId, Long addressId, UpdateAddressRequestDTO request);

    void deleteAddress(Long userId, Long addressId);

    void setDefaultAddress(Long userId, Long addressId);

    List<UserResponseDTO> batchQueryUsers(List<Long> userIds);
}
```

---

## 6. 对 API 网关异常响应的规划

后续 API 网关应统一处理两类异常：

### 6.1 业务异常

来源：

```text
AppException
```

处理方式：

```text
HTTP 状态码通常为 200
响应体 code/msg 表达业务失败
```

示例：

```json
{
  "code": "1001",
  "msg": "用户不存在",
  "data": null
}
```

### 6.2 系统异常

来源：

```text
Dubbo Filter 包装后的 AppException
```

处理方式：

```text
根据 code 映射 HTTP 状态码
```

示例：

```text
500 → HTTP 500
501 → HTTP 503 或 500
502 → HTTP 500 / 504
503 → HTTP 503
```

---

## 7. 最终结论

本次审查意见整体质量较高，尤其是以下判断非常关键：

1. RPC 返回值不应继续混用 `DTO` 和 `Response<T>`。
2. API 网关应负责最终 HTTP 响应体构建。
3. `AppException` 应成为业务异常的统一表达。
4. 非 `AppException` 的系统异常需要统一包装，否则网关处理复杂度会升高。
5. `createUserByPhone` 当前存在语义不清和并发唯一键冲突问题。
6. 默认头像应配置化，而不是硬编码或置空。

建议 UserService 后续按以下路线推进：

```text
先统一 RPC 契约
  → 再统一异常码和异常包装
  → 再明确用户创建语义
  → 再补 getProfile 和默认头像配置
  → 最后整理 Redisson 与配置中心接入方式
```

这套更新完成后，UserService 会更符合你当前对微服务、RPC、API 网关和 DDD 分层的理解，也会为后续全项目统一 RPC 契约和异常治理打基础。
