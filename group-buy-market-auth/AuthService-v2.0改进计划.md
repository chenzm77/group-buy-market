# Auth Service v2.0 改进计划

## 1. 文档目的

本文档基于 `auth服务修改意见.md` 与当前 `group-buy-market-auth` 代码状态，完成三件事：

1. 提炼用户在审查意见中明确提出的问题。
2. 标出用户当前不确定、需要进一步判断的点。
3. 给出 Auth Service v2.0 的完整改进计划。

本计划书不直接修改代码，用于指导后续 auth-service 重构与实现。

---

## 2. 当前 AuthService 现状概览

当前 auth-service 采用六模块结构：

```text
group-buy-market-auth/
├── group-buy-market-auth-api
├── group-buy-market-auth-types
├── group-buy-market-auth-domain
├── group-buy-market-auth-infrastructure
├── group-buy-market-auth-app
└── group-buy-market-auth-trigger
```

当前核心能力包括：

- 发送验证码
- 手机号验证码登录
- 手机号验证码注册
- session 刷新
- logout
- session / refreshToken 存储
- 通过 Dubbo 调 user-service 获取或创建用户
- 通过阿里云 PNVS 发送/校验验证码
- 通过 RpcContextCookieReader 读取 Cookie / attachment
- 通过 CookieWriter 向 RpcContext 写 `Set-Cookie` attachment

当前 `IAuthService`：

```java
public interface IAuthService {

    void sendVerifyCode(SendVerifyCodeRequestDTO request);

    AuthSessionResponseDTO login(PhoneCodeAuthRequestDTO request);

    AuthSessionResponseDTO register(PhoneCodeAuthRequestDTO request);

    AuthSessionResponseDTO refresh();

    void logout();
}
```

当前主要问题是：

- 仍然保留 `register` RPC，但用户已经明确希望手机号验证码登录时自动注册。
- `RpcContextCookieReader` 与新的 `RpcContext` 上下文规范冲突。
- `CookieWriter` 该不该存在，以及 Cookie 是由 auth-service 还是 gateway 写，还没有最终定论。
- PNVS 配置字段和代码读取不匹配。
- `AuthDomainServiceImpl.login/register` 职责应该合并。
- auth-service 对 user-service 的 ACL 需要适配最新 user-api。

---

## 3. 从修改意见中提炼出的明确问题

### 3.1 不再需要 `RpcContextCookieReader`

用户明确提出：

```text
RpcContextCookieReader 不要了。
```

理由：

- 现在已经规划了统一的 RpcContext 工具类。
- 短期不抽 common 包。
- 每个服务先在自己的 trigger 包中放一份 RpcContext 工具类。
- trigger 接口从工具类中获取网关透传参数。

### 3.2 不应该提供注册 RPC 接口

用户明确提出：

```text
auth 服务不提供注册 RPC 接口。
```

认证服务主要职责应是：

- 验证码
- 登录
- 续签
- 登出

注册不应作为独立 RPC 暴露。

用户期望：

```text
手机号验证码登录时，如果手机号对应用户不存在，则自动注册。
```

因此：

```text
login = 登录 + 必要时自动创建用户
register RPC 应删除
```

### 3.3 PNVS 配置和代码不一致

用户明确提出 PNVS 配置应为：

```text
SignName = 恒创联众
TemplateCode = 100001
TemplateParam = {"code":"##code##","min":"5"}
```

当前 `application.yml` 已经改成：

```yaml
aliyun:
  pnvs:
    sign-name: 恒创联众
    template-code: 100001
    template-param: {"code":"##code##","min":"5"}
```

但 `AliyunPnvsSmsVerifyProvider` 仍然存在问题：

```java
@Value("${aliyun.pnvs.scheme-code}")
private String schemeCode;

@Value("${aliyun.pnvs.template-code")
private String templateCode;
```

问题包括：

1. 代码读取的是 `scheme-code`，但配置中没有该字段。
2. `@Value("${aliyun.pnvs.template-code")` 少了右花括号 `}`。
3. 当前发送方法使用了 `setSchemeName(schemeCode)`，但用户期望使用 `sign-name`。
4. 当前没有使用 `template-param`。

### 3.4 `AuthDomainServiceImpl.login` 与 `register` 应合并

用户明确指出：

```text
AuthDomainServiceImpl 的 login 有问题，应将 login 和 register 合并。
```

具体期望：

```text
login 时：
  1. 校验手机号验证码
  2. 根据手机号查询用户
  3. 如果用户不存在，自动创建用户
  4. 创建 session 和 refreshToken
```

当前实现是：

```java
UserPrincipal userPrincipal = userProfileProvider.findByPhone(phoneNumber);
if (userPrincipal == null) {
    throw new AppException(ResponseCode.USER_NOT_FOUND.getCode(), ResponseCode.USER_NOT_FOUND.getInfo());
}
return createSession(userPrincipal);
```

这与目标不一致。

### 3.5 user-service API 已更新，auth-service ACL 需要适配

用户明确提出：

```text
user 服务更新了 API，需要 auth-service 引入最新 user-api，并修改与 user-service 通信的防腐层。
```

当前 user-service 的 `IUserService` 已经是直接返回 DTO / void，不再返回 `Response<T>`，并且当前用户接口从 RpcContext 获取 userId。

auth-service 主要依赖的是 user-service 的内部查询/创建接口：

```java
UserResponseDTO queryUserByPhone(String phone);
UserResponseDTO queryUserById(Long userId);
UserResponseDTO createUserByPhone(String phone);
```

这些接口当前仍然存在，但语义需要特别注意：

- `queryUserByPhone` 找不到用户时，是返回 null 还是抛 `USER_NOT_FOUND`？
- `createUserByPhone` 用户已存在时，是抛 `USER_ALREADY_EXISTS`。
- login 自动注册时要处理并发创建冲突。

---

## 4. 用户文档中存在的不明确点

### 4.1 CookieWriter 是否合理

用户提出了明确疑问：

```text
CookieWriter 这个工具类写得合理吗？
用 RpcContext 将 cookie 设置透传回 API 网关的思路合理吗？
业界一般是这么做的吗？
cookie 配置到底应不应该由 auth 服务做？
```

这是当前文档中最关键的不确定点。

### 4.2 auth-service 与 API 网关的职责边界

隐含问题是：

```text
登录成功后，到底是 auth-service 负责生成 Cookie 字符串，还是 gateway 根据 auth-service 返回的 token/session 信息生成 Cookie？
```

这会影响：

- CookieWriter 是否保留
- Cookie 配置归属
- AuthSessionResponseDTO 是否返回 sessionId / refreshTokenId
- 网关是否需要知道 Cookie path/domain/sameSite/secure 等配置

### 4.3 login 自动注册时如何处理 user-service 的严格创建语义

如果 user-service 已经按计划改成：

```text
createUserByPhone 已存在则抛 USER_ALREADY_EXISTS
```

那么 auth-service 的 login 自动注册需要考虑并发：

```text
两个登录请求同时发现用户不存在
  → 同时 createUserByPhone
  → 一个成功，一个 USER_ALREADY_EXISTS
```

第二个请求应该如何处理？

推荐答案是：

```text
捕获 USER_ALREADY_EXISTS
  → 再次 queryUserByPhone
  → 查到后继续创建 session
```

这应在 auth-service ACL 或 domain orchestration 中明确处理。

### 4.4 PNVS 的 `sign-name/template-code/template-param` 到底对应 SDK 哪些字段

用户给出了配置值，但需要结合阿里云 PNVS SDK 方法确认字段映射。

当前代码使用：

```java
SendSmsVerifyCodeRequest#setSchemeName
SendSmsVerifyCodeRequest#setTemplateCode
```

后续应确认是否应该：

```text
sign-name → setSignName / setSchemeName
TemplateCode → setTemplateCode
TemplateParam → setTemplateParam
```

这需要按阿里云 `dypnsapi20170525` SDK 实际模型方法为准。

---

## 5. 对 CookieWriter 和 Cookie 归属的明确判断

### 5.1 结论

我建议 v2.0 采用如下边界：

> auth-service 不直接拼 HTTP Cookie 字符串，不负责 `Set-Cookie` 的最终生成；auth-service 只负责认证领域能力，即生成 sessionId、refreshTokenId，并返回给 API 网关。API 网关负责把 sessionId / refreshTokenId 写入 HTTP Cookie。

也就是说：

```text
AuthService：生成 session / refreshToken，返回登录结果
Gateway：根据登录结果设置 HTTP Set-Cookie
```

### 5.2 为什么不建议 auth-service 继续使用 CookieWriter

当前 `CookieWriter` 做法是：

```java
RpcContext.getServerContext().setAttachment("Set-Cookie", ...)
RpcContext.getServerContext().setAttachment("Set-Cookie-2", ...)
```

这种做法技术上可行，但不建议作为长期方案。

原因：

1. **Cookie 是 HTTP 协议概念，不是 auth 领域概念**
   - auth-service 是 Dubbo provider，理论上不应该依赖 HTTP Cookie 细节。

2. **API 网关才是 HTTP 响应出口**
   - 只有网关真正面对浏览器。
   - Cookie 的 domain/path/sameSite/secure/httpOnly 本质是网关层 HTTP 响应策略。

3. **RpcContext attachment 回传 Cookie 容易形成隐式协议**
   - `Set-Cookie`、`Set-Cookie-2` 这种 key 不是业务契约，也不是强类型 DTO。
   - 后续维护人员很难从接口签名看出 auth-service 会要求网关设置 Cookie。

4. **多 Cookie 回传不优雅**
   - 现在用 `Set-Cookie`、`Set-Cookie-2` 区分多个 cookie，扩展性不够好。

5. **业界更常见做法是边缘层写 Cookie**
   - API Gateway / BFF / Web Adapter 根据认证服务返回的 token/session 信息写 HTTP Cookie。
   - 下游认证服务不直接构造 HTTP 响应头。

### 5.3 是否完全不能用 RpcContext 回传 Set-Cookie

不是。

在一些内部系统中，确实可能这样做：

```text
Provider 通过 RPC metadata 返回一些 header-like 信息
Gateway 读取后写 HTTP header
```

但这更像工程折中，不是最清晰的长期架构。

如果要这么做，至少应该封装成明确约定：

```text
x-gbm-set-cookie-session
x-gbm-set-cookie-refresh-token
```

而不是直接使用：

```text
Set-Cookie
Set-Cookie-2
```

不过本项目 v2.0 更推荐不要这样做。

### 5.4 Cookie 配置到底应该归谁管

建议归 API Gateway 管。

原因：

```text
Cookie domain/path/secure/sameSite/httpOnly 是 HTTP 交互策略
而 API Gateway 是 HTTP 出入口
```

AuthService 可以提供逻辑 TTL，例如：

```text
sessionTtlSeconds = 1800
refreshTokenTtlSeconds = 604800
```

但 Cookie 的具体写法由 Gateway 决定。

推荐边界：

```text
AuthService 配置：session TTL、refresh token TTL、验证码 TTL
Gateway 配置：cookie name、domain、path、secure、sameSite、httpOnly、maxAge
```

---

## 6. Auth Service v2.0 目标架构

### 6.1 AuthService 职责

v2.0 中 auth-service 职责收敛为：

```text
1. 发送手机号验证码
2. 手机号验证码登录
3. 登录时自动注册未存在用户
4. 创建 session
5. 创建 refreshToken
6. refreshToken 续签 session
7. logout 删除 session / refreshToken
8. 对外返回认证结果 DTO
```

不负责：

```text
1. HTTP Cookie 字符串拼接
2. HTTP 响应头设置
3. API Gateway 的 sessionId 提取
4. 前端协议格式封装
```

### 6.2 Gateway 职责

未来 API Gateway 职责：

```text
1. 接收 HTTP 请求
2. 读取 Cookie/Header 中的 sessionId / refreshToken
3. 调 auth-service login/refresh/logout
4. 根据 auth-service 返回结果写 Set-Cookie
5. 对普通业务请求校验 session
6. 查询 Redis session 或调用 auth-service 校验 session
7. 通过 RpcContext attachment 向下游服务透传用户上下文
8. 捕获 AppException 并转换 HTTP 响应
```

---

## 7. RpcContext Key 设计

继续沿用前面 user-service 改造方案中定义的统一 key。

### 7.1 网关传给服务的 key

```text
x-gbm-user-id          当前登录用户 ID
x-gbm-phone            当前登录手机号
x-gbm-role             当前用户角色
x-gbm-session-id       当前 sessionId
x-gbm-trace-id         链路追踪 ID
x-gbm-request-id       请求 ID / 幂等请求 ID
x-gbm-source           调用来源，如 gateway/admin/internal
x-gbm-refresh-token    refreshToken，仅 auth refresh/logout 场景使用
```

### 7.2 AuthService v2.0 需要读取的 key

AuthService 常规接口：

```text
sendVerifyCode：不需要上下文
login：不需要上下文
refresh：需要 x-gbm-refresh-token
logout：需要 x-gbm-session-id、x-gbm-refresh-token
```

### 7.3 AuthService 不建议回传的 key

v2.0 不建议通过 RpcContext 回传：

```text
Set-Cookie
Set-Cookie-2
x-gbm-set-cookie-session
x-gbm-set-cookie-refresh-token
```

而是通过 DTO 返回：

```text
sessionId
refreshTokenId
sessionTtlSeconds
refreshTokenTtlSeconds
```

由 Gateway 写 Cookie。

---

## 8. Auth API v2.0 契约建议

### 8.1 删除 register RPC

从 `IAuthService` 中移除：

```java
AuthSessionResponseDTO register(PhoneCodeAuthRequestDTO request);
```

保留：

```java
void sendVerifyCode(SendVerifyCodeRequestDTO request);
AuthSessionResponseDTO login(PhoneCodeAuthRequestDTO request);
AuthSessionResponseDTO refresh();
void logout();
```

### 8.2 AuthSessionResponseDTO 建议增强

当前 DTO 应包含足够信息给 Gateway 写 Cookie：

```java
public class AuthSessionResponseDTO implements Serializable {
    private Long userId;
    private String phone;
    private String nickname;
    private String avatar;
    private String role;
    private String sessionId;
    private String refreshTokenId;
    private Long sessionTtlSeconds;
    private Long refreshTokenTtlSeconds;
}
```

说明：

- `sessionId`：给 Gateway 写 session cookie。
- `refreshTokenId`：给 Gateway 写 refresh cookie。
- TTL：给 Gateway 设置 Max-Age。
- Cookie 配置本身仍归 Gateway。

### 8.3 refresh 返回值

`refresh()` 成功后应返回新的：

```text
sessionId
refreshTokenId
```

并让旧 refreshToken 失效。

当前代码已经有类似逻辑：

```java
authSessionRepository.deleteRefreshToken(refreshTokenId);
return createSession(userPrincipal);
```

这个方向是对的。

---

## 9. Trigger 层改造计划

### 9.1 删除 RpcContextCookieReader

删除或废弃：

```text
group-buy-market-auth-trigger/src/main/java/com/github/chenzm77/auth/trigger/rpc/RpcContextCookieReader.java
```

### 9.2 新增 RpcAuthContext / RpcUserContext

短期在 auth-service trigger 包下新增：

```text
group-buy-market-auth-trigger/src/main/java/com/github/chenzm77/auth/trigger/context/RpcAuthContext.java
```

建议能力：

```java
String getSessionId();
String getSessionIdRequired();
String getRefreshToken();
String getRefreshTokenRequired();
Long getUserId();
Long getUserIdRequired();
String getPhone();
String getRole();
String getTraceId();
String getRequestId();
```

AuthServiceRpc 使用：

```java
@Override
public AuthSessionResponseDTO refresh() {
    String refreshToken = rpcAuthContext.getRefreshTokenRequired();
    return authApplicationService.refresh(refreshToken);
}

@Override
public void logout() {
    String sessionId = rpcAuthContext.getSessionId();
    String refreshToken = rpcAuthContext.getRefreshToken();
    authApplicationService.logout(sessionId, refreshToken);
}
```

### 9.3 Trigger 层不再处理 Cookie 字符串

Trigger 层只读取 RpcContext attachment，不解析 Cookie。

Cookie 解析由 Gateway 完成。

---

## 10. App 层改造计划

### 10.1 删除 CookieWriter 依赖

当前 `AuthApplicationService`：

```java
@Resource
private CookieWriter cookieWriter;
```

v2.0 中删除该依赖。

当前：

```java
cookieWriter.writeLoginCookies(...)
cookieWriter.clearCookies()
```

v2.0 中删除。

AppService 只负责返回 DTO。

### 10.2 合并 register 方法

删除：

```java
public AuthSessionResponseDTO register(String phone, String code)
```

保留：

```java
public AuthSessionResponseDTO login(String phone, String code)
```

`login` 内部调用 domain 的新方法，例如：

```java
AuthDomainService.SessionCreateResult result = authDomainService.loginOrRegister(phone, code);
return toResponse(result);
```

### 10.3 toResponse 增强

`toResponse` 应返回：

```text
userId
phone
nickname
avatar
role
sessionId
refreshTokenId
sessionTtlSeconds
refreshTokenTtlSeconds
```

因此 `SessionCreateResult` 也应能提供 refreshTokenId 和 TTL。

---

## 11. Domain 层改造计划

### 11.1 AuthDomainService 接口调整

当前：

```java
SessionCreateResult login(String phone, String code);
SessionCreateResult register(String phone, String code);
```

建议改为：

```java
SessionCreateResult login(String phone, String code);
```

或者更明确：

```java
SessionCreateResult loginOrRegister(String phone, String code);
```

我建议 RPC/API 层仍叫：

```text
login
```

domain 层可以叫：

```text
loginOrRegister
```

这样表达更清楚。

### 11.2 loginOrRegister 流程

```text
1. 构造 PhoneNumber
2. 校验验证码
3. userProfileProvider.findByPhone(phone)
4. 如果用户不存在：userProfileProvider.createByPhone(phone)
5. 如果并发创建冲突：再次 findByPhone(phone)
6. 如果用户仍不存在：抛 SYSTEM_ERROR 或 USER_NOT_FOUND
7. 校验用户状态是否禁用
8. 创建 session
9. 创建 refreshToken
10. 保存 session 和 refreshToken
11. 返回 SessionCreateResult
```

### 11.3 用户禁用校验

当前 `UserPrincipal` 有 `status` 字段，但 login 流程没有明确检查禁用。

建议在创建 session 前校验：

```text
如果 userPrincipal.status == BANNED
  → throw USER_BANNED
```

需要统一 user/auth 对用户状态值的理解。

### 11.4 Session TTL 配置化

当前 domain 中硬编码：

```java
private static final long SESSION_TTL_SECONDS = 30 * 60L;
private static final long REFRESH_TOKEN_TTL_SECONDS = 7 * 24 * 60 * 60L;
```

v2.0 建议配置化：

```yaml
auth:
  session:
    ttl-seconds: 1800
    refresh-token-ttl-seconds: 604800
```

注意：

- 配置读取不建议放 domain。
- 可由 app 层配置类传入 domain service，或由 domain service 接收配置属性 bean。
- 当前项目如果允许 domain 依赖 Spring，可以短期用 `@Value`，但长期更推荐通过配置对象注入。

---

## 12. Infrastructure 层改造计划

### 12.1 PNVS 配置类增强

当前 `AliyunPnvsProperties` 只有：

```java
private String accessKeyId;
private String accessKeySecret;
private String endpoint;
```

建议补充：

```java
private String signName;
private String templateCode;
private String templateParam;
```

### 12.2 AliyunPnvsSmsVerifyProvider 改造

当前问题：

```java
@Value("${aliyun.pnvs.scheme-code}")
private String schemeCode;

@Value("${aliyun.pnvs.template-code")
private String templateCode;
```

建议改为注入：

```java
@Resource
private AliyunPnvsProperties properties;
```

然后按 SDK 字段设置：

```java
request.setPhoneNumber(phoneNumber.getValue());
request.setSignName(properties.getSignName());
request.setTemplateCode(properties.getTemplateCode());
request.setTemplateParam(properties.getTemplateParam());
```

如果 SDK 当前类没有 `setSignName`，而是使用 `setSchemeName`，则需要根据 SDK 实际方法调整为：

```java
request.setSchemeName(properties.getSignName());
```

但从配置语义上，服务内部统一叫 `signName`。

### 12.3 CheckSmsVerifyCodeRequest 是否需要 sign/template

校验验证码时当前设置：

```java
request.setPhoneNumber(phoneNumber.getValue());
request.setVerifyCode(code);
request.setSchemeName(schemeCode);
```

v2.0 需要确认 SDK 要求。原则上：

- 如果校验接口需要签名名/方案名，则使用 `signName`。
- 如果不需要 `templateCode/templateParam`，不要多传。

### 12.4 UserServiceProfileProvider 改造

当前：

```java
return toPrincipal(userService.queryUserByPhone(phoneNumber.getValue()));
return toPrincipal(userService.queryUserById(userId));
return toPrincipal(userService.createUserByPhone(phoneNumber.getValue()));
```

需要适配 user-service 最新行为：

1. `queryUserByPhone` 找不到用户时，如果抛 `USER_NOT_FOUND`，auth-service ACL 应捕获并返回 null。
2. `createUserByPhone` 用户已存在时，如果抛 `USER_ALREADY_EXISTS`，auth-service 应提供可恢复逻辑。
3. 其他 AppException 应继续向上抛或转换为 auth-service 的 AppException。

建议在 ACL 中新增更明确方法：

```java
UserPrincipal findByPhone(PhoneNumber phoneNumber);
UserPrincipal findById(Long userId);
UserPrincipal createByPhone(PhoneNumber phoneNumber);
UserPrincipal createByPhoneOrFindExisting(PhoneNumber phoneNumber);
```

或者把并发冲突处理放在 domain `loginOrRegister` 中。

我更建议在 ACL 层封装 user-service 异常细节，让 domain 只看到：

```text
findByPhone → null / UserPrincipal
createByPhone → UserPrincipal / AppException
```

---

## 13. Types 层改造计划

### 13.1 ResponseCode 调整

如果删除独立注册接口，以下错误码可能不再直接用于 auth RPC：

```text
USER_NOT_FOUND("1001", "用户不存在，请注册")
USER_ALREADY_EXISTS("1003", "用户已注册")
```

建议调整语义：

```text
USER_NOT_FOUND("1001", "用户不存在")
USER_ALREADY_EXISTS("1003", "用户已存在")
```

登录自动注册后，`USER_NOT_FOUND` 只用于 refresh 时 refreshToken 指向的用户不存在等异常情况。

### 13.2 增加未认证/上下文缺失错误码

建议新增：

```text
UNAUTHORIZED("401", "用户未登录")
RPC_CONTEXT_MISSING("5001", "RPC上下文缺失")
```

`refreshToken` 缺失可继续使用：

```text
REFRESH_TOKEN_INVALID("4003", "刷新令牌无效，请重新登录")
```

---

## 14. Cookie / Token 返回模型设计

### 14.1 推荐模型

AuthService 返回认证结果 DTO，不写 Cookie：

```text
AuthSessionResponseDTO
  - userId
  - phone
  - nickname
  - avatar
  - role
  - sessionId
  - refreshTokenId
  - sessionTtlSeconds
  - refreshTokenTtlSeconds
```

Gateway 根据 DTO 写：

```text
Set-Cookie: gbm_session_id=xxx; HttpOnly; Max-Age=1800; Path=/; SameSite=Lax; Secure
Set-Cookie: gbm_refresh_token=yyy; HttpOnly; Max-Age=604800; Path=/auth/refresh; SameSite=Lax; Secure
```

### 14.2 logout

AuthService logout：

```text
1. 从 RpcAuthContext 获取 sessionId / refreshToken
2. 删除 Redis session / refreshToken
3. 返回 void
```

Gateway logout：

```text
1. 调 authService.logout()
2. 清理 HTTP Cookie
```

也就是说，清 Cookie 同样归 Gateway。

---

## 15. 推荐落地顺序

### P0：删除 register 契约并合并登录注册

涉及：

```text
group-buy-market-auth-api/IAuthService.java
group-buy-market-auth-trigger/AuthServiceRpc.java
group-buy-market-auth-app/AuthApplicationService.java
group-buy-market-auth-domain/AuthDomainService.java
group-buy-market-auth-domain/AuthDomainServiceImpl.java
```

目标：

```text
login = 手机号验证码登录，用户不存在则自动注册
```

### P0：替换 RpcContextCookieReader

新增：

```text
trigger/context/RpcAuthContext.java
```

删除或废弃：

```text
trigger/rpc/RpcContextCookieReader.java
```

### P0：移除 CookieWriter 写 Cookie 职责

处理：

```text
AuthApplicationService 不再调用 CookieWriter
CookieWriter 删除或废弃
CookieProperties 后续迁移到 Gateway
```

### P0：AuthSessionResponseDTO 增强

补充：

```text
phone
refreshTokenId
sessionTtlSeconds
refreshTokenTtlSeconds
```

### P1：PNVS 配置修正

处理：

```text
AliyunPnvsProperties 增加 signName/templateCode/templateParam
AliyunPnvsSmsVerifyProvider 改为读取 properties
修复 @Value 缺右花括号问题
发送验证码时设置 signName/templateCode/templateParam
```

### P1：UserService ACL 适配

处理：

```text
适配最新 user-api
处理 queryUserByPhone 找不到用户的语义
处理 createUserByPhone 并发已存在异常
```

### P1：用户禁用校验

处理：

```text
登录/刷新创建 session 前检查 user status
```

### P2：Session TTL 配置化

处理：

```text
auth.session.ttl-seconds
auth.session.refresh-token-ttl-seconds
```

### P2：未来抽公共 RpcContext 工具包

等 user/auth/order/refund 等服务均使用后，考虑抽：

```text
group-buy-market-common-rpc
```

---

## 16. v2.0 完整流程设计

### 16.1 发送验证码

```text
Gateway
  → authService.sendVerifyCode(phone)
  → AuthDomainService.sendVerifyCode
  → SmsVerifyProvider.sendVerifyCode
  → Aliyun PNVS
```

### 16.2 登录 / 自动注册

```text
Gateway
  → authService.login(phone, code)
  → 校验验证码
  → userProfileProvider.findByPhone
    → 存在：返回 UserPrincipal
    → 不存在：userProfileProvider.createByPhone
      → 并发已存在：再次 findByPhone
  → 校验用户状态
  → 创建 session
  → 创建 refreshToken
  → 保存 Redis
  → 返回 AuthSessionResponseDTO(sessionId, refreshTokenId, ttl...)
  → Gateway 写 Cookie
```

### 16.3 续签

```text
Gateway 从 Cookie/Header 读取 refreshToken
  → RpcContext attachment: x-gbm-refresh-token
  → authService.refresh()
  → RpcAuthContext.getRefreshTokenRequired()
  → 校验 refreshToken
  → 删除旧 refreshToken
  → 查询用户
  → 创建新 session + refreshToken
  → 返回 AuthSessionResponseDTO
  → Gateway 重写 Cookie
```

### 16.4 登出

```text
Gateway 从 Cookie/Header 读取 sessionId、refreshToken
  → RpcContext attachment: x-gbm-session-id / x-gbm-refresh-token
  → authService.logout()
  → 删除 Redis session / refreshToken
  → Gateway 清 Cookie
```

---

## 17. 最终结论

本次修改意见整体方向正确。

Auth Service v2.0 应该完成以下核心转变：

```text
从：登录、注册、Cookie 读写混杂的认证服务
到：验证码 + 登录自动注册 + session/refreshToken 管理的纯认证服务
```

关键原则：

1. 不再暴露独立 `register` RPC。
2. `login` 负责手机号验证码登录，用户不存在时自动注册。
3. 不再使用 `RpcContextCookieReader` 解析 Cookie。
4. 统一使用 `RpcAuthContext` 从网关透传的 attachment 中读取 sessionId / refreshToken。
5. 不建议 auth-service 继续通过 `CookieWriter` 拼接 `Set-Cookie`。
6. Cookie 的最终生成和清理由 API Gateway 负责。
7. auth-service 返回 sessionId、refreshTokenId、TTL，让 Gateway 写 Cookie。
8. PNVS 配置与 SDK 调用需要修正。
9. auth-service 的 user-service ACL 需要适配最新 user-api 与严格创建语义。

这样改完后，auth-service 的边界会更清晰，也更适合后续接 API Gateway、统一异常处理、统一 RpcContext 透传和全项目认证上下文治理。
