# UserService 改造方案2：RpcContext 用户上下文透传

## 1. 背景

在上一版 UserService 改造中，我们已经倾向于将 Dubbo RPC 接口返回值从 `Response<T>` 调整为直接返回 DTO / void，并通过 `AppException` 表达业务异常。

本次发现的新问题是：

> RPC 接口不应该在所有需要当前用户身份的地方显式传 `userId`。

原因是用户身份本质上来自登录态，而不是前端可直接信任的业务参数。

未来请求链路应为：

```text
前端 HTTP 请求
  → API 网关读取 Cookie / Header 中的 sessionId
  → 网关查 Redis session
  → 得到当前登录用户信息
  → 网关通过 Dubbo RpcContext attachment 透传用户上下文
  → 后端 Dubbo provider trigger 层读取 RpcContext
  → trigger 调用 app service
```

因此，类似“当前用户修改资料”“当前用户查询地址”“当前用户新增地址”这类接口，不应该让前端或网关把 `userId` 作为普通业务入参传给 RPC 方法，而应该由服务端从 RpcContext 中获取当前用户。

---

## 2. 对该思路的评价

### 2.1 结论

这个思路是合理的，也是 Dubbo 微服务体系里比较典型的实现方式。

更准确地说，它属于：

```text
网关统一认证鉴权
  → 用户上下文通过 RPC attachment 透传
  → Provider 侧从 RpcContext 获取调用上下文
```

这和 HTTP 系统里用 `ThreadLocal / RequestContextHolder / SecurityContext` 获取当前用户上下文类似，只是 Dubbo 场景下上下文载体变成了 `RpcContext attachment`。

### 2.2 为什么不建议 RPC 方法到处显式传 `userId`

如果 RPC 方法形参里到处出现：

```java
updateProfile(Long userId, UpdateProfileRequestDTO request)
listAddresses(Long userId)
addAddress(Long userId, AddAddressRequestDTO request)
```

会带来几个问题：

1. **安全语义不清晰**
   - 这个 `userId` 是前端传的？网关传的？还是内部服务传的？
   - 如果没有统一约束，容易出现越权风险。

2. **污染接口模型**
   - 当前登录用户是调用上下文，不是业务命令本身。
   - DTO / method parameter 应尽量表达业务入参，而不是承载认证上下文。

3. **网关职责不明确**
   - 既然网关已经负责 session 校验，就应该由网关统一注入用户上下文。
   - 下游服务不应该再信任客户端传入的 userId。

4. **后续多服务重复问题**
   - user、order、refund、fulfillment 等服务都会需要当前用户。
   - 如果每个接口都显式传 userId，会越来越乱。

因此，“当前用户信息”更适合通过 RpcContext 透传，而不是作为普通 RPC 形参。

---

## 3. 需要注意的边界

这个方案不是说所有接口都不能有 `userId`。

应区分两类接口。

### 3.1 当前用户接口：不显式传 userId

这类接口表达的是“当前登录用户做某事”：

```text
getProfile
updateProfile
listMyAddresses
addMyAddress
updateMyAddress
deleteMyAddress
setDefaultAddress
createOrder
applyRefund
```

这些接口的 userId 应来自 RpcContext。

示例：

```java
UserResponseDTO getProfile();
void updateProfile(UpdateProfileRequestDTO request);
List<AddressResponseDTO> listAddresses();
AddressResponseDTO addAddress(AddAddressRequestDTO request);
```

### 3.2 内部查询接口：可以显式传 userId

这类接口不是“当前用户行为”，而是内部服务根据业务对象查询用户信息：

```text
订单服务查询订单用户信息
履约服务查询地址快照
auth 服务根据 userId 查询用户资料
运营后台按 userId 查询用户
```

这些接口可以保留 userId 参数：

```java
UserResponseDTO queryUserById(Long userId);
List<UserResponseDTO> batchQueryUsers(List<Long> userIds);
```

所以最终原则是：

```text
当前登录用户上下文：走 RpcContext
业务对象明确指定的 userId：走方法参数
```

---

## 4. 网关侧实现复杂度评估

虽然当前网关还没做，但这个方案需要提前考虑网关复杂度。

### 4.1 网关需要承担的职责

网关需要完成：

```text
1. 从 Cookie / Header 中读取 sessionId
2. 根据 sessionId 查询 Redis session
3. 校验 session 是否存在、是否过期、是否被撤销
4. 解析 userId、phone、role 等用户信息
5. 将用户上下文写入 Dubbo RpcContext attachment
6. 调用下游 Dubbo 服务
7. 捕获 AppException / 系统异常
8. 转换为 HTTP 响应
```

这个复杂度是合理的，因为网关本来就应该承担统一认证、上下文注入和协议转换职责。

### 4.2 网关伪代码

```java
Session session = sessionRepository.get(sessionId);
if (session == null || session.expired()) {
    throw new AppException(ResponseCode.SESSION_EXPIRED.getCode(), ResponseCode.SESSION_EXPIRED.getInfo());
}

RpcContext.getClientAttachment().setAttachment("x-gbm-user-id", String.valueOf(session.getUserId()));
RpcContext.getClientAttachment().setAttachment("x-gbm-phone", session.getPhone());
RpcContext.getClientAttachment().setAttachment("x-gbm-role", session.getRole());
RpcContext.getClientAttachment().setAttachment("x-gbm-session-id", sessionId);
```

Dubbo 2.7 环境下不同版本 API 略有差异，可能使用：

```java
RpcContext.getContext().setAttachment(key, value);
```

或者：

```java
RpcContext.getClientAttachment().setAttachment(key, value);
```

具体以后按项目 Dubbo 版本实测确定。

### 4.3 网关注意事项

网关注入 attachment 时要注意：

1. attachment 只在当前 RPC 调用上下文有效，不要跨请求复用。
2. 不要传敏感信息，例如密码、验证码、完整 token 明文。
3. userId、role、sessionId 可以传。
4. refreshToken 只在 auth refresh/logout 场景需要，其他服务不应该感知。
5. 网关调用多个 Dubbo 服务时，每次调用前都要确保 attachment 已设置。
6. 异步线程中使用 RpcContext 要特别小心，不能默认继承主线程上下文。

---

## 5. RpcContext KV 名设计

建议统一使用项目级前缀，避免和 Dubbo 内部 key、HTTP header key 或其他框架 key 冲突。

项目名为 `group-buy-market`，可缩写为 `gbm`。

### 5.1 推荐 key

```text
x-gbm-user-id       当前登录用户 ID
x-gbm-phone         当前登录手机号
x-gbm-role          当前用户角色
x-gbm-session-id    当前会话 ID
x-gbm-trace-id      链路追踪 ID
x-gbm-request-id    请求 ID / 幂等请求 ID，按场景可选
x-gbm-source        调用来源，如 gateway/admin/internal
x-gbm-refresh-token refresh token，仅 auth service 特定接口使用
```

### 5.2 为什么用 `x-gbm-*`

原因：

1. `x-` 风格贴近 HTTP header / metadata 语义。
2. `gbm` 表示项目命名空间，避免 key 污染。
3. key 全小写，便于跨协议、跨语言处理。
4. 后续如果 gateway 同时支持 HTTP header 到 RPC attachment 映射，可以直接复用。

### 5.3 不建议的 key

不建议使用：

```text
userId
phone
role
sessionId
Cookie
Authorization
```

原因：

- 太通用，容易冲突。
- `Cookie` / `Authorization` 是 HTTP 语义，不应该直接污染内部 RPC 上下文。
- `userId` 这种 key 缺少命名空间，不适合作为全项目公共 attachment key。

---

## 6. 可复用工具类设计

该工具类不应该只放在 user-service 内部，因为所有服务都需要读取当前用户上下文。

理想位置是后续抽一个公共模块，例如：

```text
group-buy-market-common
```

或：

```text
group-buy-market-rpc-context
```

短期如果不想新增公共模块，可以先在各服务复制一份，或先在 user-service 内形成标准实现，后续抽取。

### 6.1 工具类建议命名

```java
RpcUserContext
```

或：

```java
RpcContextHolder
```

我更建议：

```java
RpcUserContext
```

因为它表达的是“从 RPC 上下文中读取用户信息”。

### 6.2 建议能力

```java
Long getUserId();
Long getUserIdRequired();
String getPhone();
String getRole();
String getSessionId();
String getTraceId();
String getRequestId();
String getRefreshToken();
boolean isAdmin();
```

其中：

- `getUserId()`：没有则返回 null。
- `getUserIdRequired()`：没有则抛 `AppException(SESSION_EXPIRED / UNAUTHORIZED)`。
- `getRefreshToken()`：主要给 auth service 用。

### 6.3 工具类示例

```java
@Component
public class RpcUserContext {

    public static final String USER_ID = "x-gbm-user-id";
    public static final String PHONE = "x-gbm-phone";
    public static final String ROLE = "x-gbm-role";
    public static final String SESSION_ID = "x-gbm-session-id";
    public static final String TRACE_ID = "x-gbm-trace-id";
    public static final String REQUEST_ID = "x-gbm-request-id";
    public static final String SOURCE = "x-gbm-source";
    public static final String REFRESH_TOKEN = "x-gbm-refresh-token";

    public Long getUserId() {
        String value = getAttachment(USER_ID);
        return value == null || value.isEmpty() ? null : Long.valueOf(value);
    }

    public Long getUserIdRequired() {
        Long userId = getUserId();
        if (userId == null) {
            throw new AppException(ResponseCode.SESSION_EXPIRED.getCode(), ResponseCode.SESSION_EXPIRED.getInfo());
        }
        return userId;
    }

    public String getPhone() {
        return getAttachment(PHONE);
    }

    public String getRole() {
        return getAttachment(ROLE);
    }

    public String getSessionId() {
        return getAttachment(SESSION_ID);
    }

    public String getRefreshToken() {
        return getAttachment(REFRESH_TOKEN);
    }

    private String getAttachment(String key) {
        String value = RpcContext.getServerContext().getAttachment(key);
        if (value == null || value.isEmpty()) {
            value = RpcContext.getContext().getAttachment(key);
        }
        return value;
    }
}
```

注意：示例中的 `ResponseCode.SESSION_EXPIRED` 需要各服务具备统一异常码，或者未来抽公共错误码。

---

## 7. AuthService 的特殊性

AuthService 与普通业务服务不同。

普通业务服务通常只需要：

```text
userId
role
sessionId
traceId
```

AuthService 还需要：

```text
refreshToken
```

因为：

```text
refresh 接口需要 refreshToken
logout 接口可能同时需要 sessionId 和 refreshToken
```

当前 auth-service 已经有：

```text
RpcContextCookieReader
```

它既支持从 attachment 中直接读取 session/refresh token，也支持解析 Cookie。

后续网关建好后，建议逐步调整为：

```text
网关解析 Cookie/Header
  → attachment 透传 x-gbm-session-id / x-gbm-refresh-token
  → AuthService 不再直接解析 Cookie
```

这样 auth-service 就不依赖 HTTP Cookie 语义，而是只依赖 RPC 上下文。

---

## 8. UserService 改造方案 2

### 8.1 IUserService 接口建议调整

当前部分接口显式传 `userId`：

```java
UserResponseDTO getProfile(Long userId);
void updateProfile(Long userId, UpdateProfileRequestDTO request);
List<AddressResponseDTO> listAddresses(Long userId);
AddressResponseDTO addAddress(Long userId, AddAddressRequestDTO request);
void updateAddress(Long userId, Long addressId, UpdateAddressRequestDTO request);
void deleteAddress(Long userId, Long addressId);
void setDefaultAddress(Long userId, Long addressId);
```

建议区分“当前用户接口”和“内部查询接口”。

建议改为：

```java
public interface IUserService {

    UserResponseDTO getProfile();

    UserResponseDTO queryUserById(Long userId);

    UserResponseDTO queryUserByPhone(String phone);

    UserResponseDTO createUserByPhone(String phone);

    void updateProfile(UpdateProfileRequestDTO request);

    List<AddressResponseDTO> listAddresses();

    AddressResponseDTO addAddress(AddAddressRequestDTO request);

    void updateAddress(Long addressId, UpdateAddressRequestDTO request);

    void deleteAddress(Long addressId);

    void setDefaultAddress(Long addressId);

    List<UserResponseDTO> batchQueryUsers(List<Long> userIds);
}
```

### 8.2 UserServiceRpc 改造

`trigger/rpc/UserServiceRpc` 中注入：

```java
@Resource
private RpcUserContext rpcUserContext;
```

然后当前用户类接口从上下文取 userId：

```java
@Override
public UserResponseDTO getProfile() {
    Long userId = rpcUserContext.getUserIdRequired();
    UserEntity user = userApplicationService.queryUserById(userId);
    return toUserDTO(user);
}

@Override
public void updateProfile(UpdateProfileRequestDTO request) {
    Long userId = rpcUserContext.getUserIdRequired();
    userApplicationService.updateProfile(userId, request.getNickname(), request.getAvatar());
}

@Override
public List<AddressResponseDTO> listAddresses() {
    Long userId = rpcUserContext.getUserIdRequired();
    return userApplicationService.listAddresses(userId).stream()
            .map(this::toAddressDTO)
            .collect(Collectors.toList());
}
```

这样 app/domain 层仍然可以接收明确的 `userId`，因为进入应用层后 userId 已经是可信上下文，而不是前端普通参数。

### 8.3 App 层是否改造

短期不需要大改。

`UserApplicationService` 可以继续保留：

```java
updateProfile(Long userId, String nickname, String avatar)
listAddresses(Long userId)
addAddress(Long userId, AddressEntity entity)
```

原因：

- app 层用例编排需要明确知道操作哪个 user。
- 由 trigger 从 RpcContext 取出 userId 后传给 app，是清晰的。
- 不建议让 app/domain 层直接依赖 RpcContext。

原则：

```text
RpcContext 只允许 trigger / RPC adapter 层读取
app/domain 层不直接感知 RpcContext
```

### 8.4 queryUserById 是否保留 userId 参数

保留。

因为它是内部查询接口，不是“当前用户操作”。

例如：

```text
auth-service 根据 userId 查询 profile
order-service 查询订单用户
fulfillment-service 构建地址快照
```

这种接口显式传 userId 是合理的。

---

## 9. 当前用户接口命名建议

为了避免歧义，建议将“当前用户地址”接口命名得更明确：

```java
List<AddressResponseDTO> listMyAddresses();
AddressResponseDTO addMyAddress(AddAddressRequestDTO request);
void updateMyAddress(Long addressId, UpdateAddressRequestDTO request);
void deleteMyAddress(Long addressId);
void setMyDefaultAddress(Long addressId);
```

但如果你希望 API 保持简洁，也可以继续使用：

```java
listAddresses
addAddress
updateAddress
deleteAddress
setDefaultAddress
```

只要约定这些接口默认操作当前 RpcContext 用户即可。

我个人建议在 RPC 契约中保留简洁命名，在网关 HTTP API 层用 `/users/me/addresses` 这样的 REST 路径体现“当前用户”。

---

## 10. 该方案是否典型

该方案是典型的。

常见实现模式包括：

```text
HTTP 网关 / BFF / API 层
  → 认证 session/token
  → 构造 UserContext
  → 通过 RPC metadata / attachment / header 传递
  → 下游服务 trigger 层读取上下文
  → app/domain 层只接收明确业务参数
```

在不同技术栈中对应为：

```text
Spring MVC：HandlerInterceptor + ThreadLocal
Spring Security：SecurityContextHolder
gRPC：Metadata
Dubbo：RpcContext attachment
OpenFeign：RequestInterceptor + Header
```

因此，用 RpcContext attachment 传递用户上下文，是 Dubbo 微服务里很自然的做法。

---

## 11. 风险与约束

### 11.1 不要在 domain 层读取 RpcContext

错误做法：

```text
domain service 内部调用 RpcContext.getContext()
```

原因：

- domain 被技术框架污染
- 单元测试困难
- 领域模型依赖 RPC 运行时

正确做法：

```text
trigger 读取 RpcContext
  → app service 参数传递
  → domain service 正常执行业务
```

### 11.2 内部服务调用要区分用户上下文和业务 userId

有些内部异步消费、定时任务、系统调用没有当前用户。

例如：

```text
订单超时关单
库存幽灵补偿
团超时处理
MQ consumer 处理支付成功
```

这些场景不能强制要求 RpcContext 中一定有 userId。

所以工具类要提供：

```java
getUserId()
getUserIdRequired()
```

分别用于可选和必填场景。

### 11.3 不要信任前端传来的 userId

如果 HTTP API 里前端传 `userId`，网关也不应该直接透传它作为当前用户。

当前用户必须来自：

```text
session / token 校验结果
```

而不是：

```text
request body / query parameter
```

### 11.4 refreshToken 只给 auth-service

不建议所有服务都能拿到 refreshToken。

更好的做法：

- 普通服务只透传 `userId/sessionId/role/traceId`
- auth refresh/logout 场景才透传 `x-gbm-refresh-token`

---

## 12. 推荐落地顺序

### P0：先定义 RpcContext KV 规范

统一 key：

```text
x-gbm-user-id
x-gbm-phone
x-gbm-role
x-gbm-session-id
x-gbm-trace-id
x-gbm-request-id
x-gbm-source
x-gbm-refresh-token
```

### P0：在 user-service trigger 层增加 RpcUserContext

短期先放在：

```text
group-buy-market-user-trigger/src/main/java/com/github/chenzm77/user/trigger/context/RpcUserContext.java
```

后续抽公共模块。

### P0：调整 UserService 当前用户类 RPC 方法

将：

```java
getProfile(Long userId)
updateProfile(Long userId, ...)
listAddresses(Long userId)
```

调整为：

```java
getProfile()
updateProfile(...)
listAddresses()
```

### P1：auth-service 复用同一上下文规范

将 `RpcContextCookieReader` 后续替换或改造为：

```text
RpcUserContext + RpcAuthContext
```

其中 auth 特有能力包括：

```text
getRefreshToken()
getSessionId()
```

### P1：网关实现时注入 attachment

网关做 session 校验后统一设置 RpcContext attachment。

### P2：抽公共模块

当 user/auth/order/refund 等服务都需要该工具类时，再抽：

```text
group-buy-market-common-rpc
```

或：

```text
group-buy-market-common
```

避免每个服务复制代码。

---

## 13. 最终结论

你的思路是正确的。

更完整地说：

> 对于“当前登录用户”的信息，不应该通过 RPC 方法形参传递，而应该由 API 网关完成认证后，通过 Dubbo RpcContext attachment 透传到 Provider。Provider 的 trigger 层通过统一工具类读取当前用户上下文，再调用 app service。内部查询类接口仍然可以显式传 userId。RpcContext 只应停留在 trigger / adapter 层，不应污染 app/domain 层。

这是一种典型的 Dubbo 微服务实现方式，也能很好地配合未来 API 网关做统一认证、异常处理和 HTTP 响应封装。
