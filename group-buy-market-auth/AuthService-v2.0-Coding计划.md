# AuthService v2.0 Coding 计划

## 1. 目标

将 `group-buy-market-auth` 重构为 v2.0 认证服务。

v2.0 最终语义：

```text
验证码登录 = 手机号验证码校验 + 用户不存在自动创建 + 创建 session + 创建 refreshToken
refresh = 基于 refreshToken 续签 session / refreshToken
logout = 删除 session / refreshToken
```

明确边界：

```text
AuthService 只负责认证领域能力，不负责 HTTP Cookie 写入。
Gateway 负责 Cookie 解析、写入、清理、HTTP 响应裁剪、RpcContext attachment 注入。
```

---

## 2. 不做事项

本次 auth-service v2.0 coding 不做：

```text
1. 不实现 API Gateway。
2. 不写 HTTP Cookie。
3. 不通过 RpcContext 回传 Set-Cookie。
4. 不抽 common 公共包。
5. 不新增独立注册 RPC。
6. 不把 sessionId / refreshTokenId 暴露给最终 HTTP response body。
```

说明：

- auth-service RPC 返回的 credential 只给 Gateway 内部使用。
- Gateway 后续必须将 credential 写入 HttpOnly Cookie，并从 HTTP body 中裁剪掉 credential。

---

## 3. RpcContext 约定

### 3.1 Gateway → AuthService attachment key

统一使用以下 key：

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

### 3.2 AuthService 需要读取的 key

```text
refresh(): x-gbm-refresh-token 必填
logout(): x-gbm-session-id 可选，x-gbm-refresh-token 可选，但至少应有一个
```

### 3.3 AuthService 不回传以下 key

```text
Set-Cookie
Set-Cookie-2
x-gbm-set-cookie-session
x-gbm-set-cookie-refresh-token
```

---

## 4. API 模块改造

### 4.1 修改 `IAuthService`

文件：

```text
group-buy-market-auth-api/src/main/java/com/github/chenzm77/auth/api/IAuthService.java
```

目标接口：

```java
public interface IAuthService {

    void sendVerifyCode(SendVerifyCodeRequestDTO request);

    AuthTokenIssueResultDTO login(PhoneCodeAuthRequestDTO request);

    AuthTokenIssueResultDTO refresh();

    void logout();
}
```

删除：

```java
AuthSessionResponseDTO register(PhoneCodeAuthRequestDTO request);
```

### 4.2 新增 RPC 内部返回 DTO

新增：

```text
group-buy-market-auth-api/src/main/java/com/github/chenzm77/auth/api/dto/AuthTokenIssueResultDTO.java
group-buy-market-auth-api/src/main/java/com/github/chenzm77/auth/api/dto/AuthUserDTO.java
group-buy-market-auth-api/src/main/java/com/github/chenzm77/auth/api/dto/AuthCredentialDTO.java
```

建议结构：

```java
public class AuthTokenIssueResultDTO implements Serializable {
    private AuthUserDTO user;
    private AuthCredentialDTO credential;
}
```

```java
public class AuthUserDTO implements Serializable {
    private Long userId;
    private String phone;
    private String nickname;
    private String avatar;
    private String role;
}
```

```java
public class AuthCredentialDTO implements Serializable {
    private String sessionId;
    private String refreshTokenId;
    private Long sessionTtlSeconds;
    private Long refreshTokenTtlSeconds;
}
```

注意：

```text
AuthCredentialDTO 只允许 Gateway 内部使用，不允许最终透传给浏览器响应体。
```

### 4.3 处理旧 DTO

`AuthSessionResponseDTO` 可选择：

```text
1. 暂时保留但不再被 IAuthService 使用；或
2. 如果无其他引用，删除。
```

建议先保留，降低一次性删除风险。

---

## 5. Trigger 模块改造

### 5.1 删除/废弃 `RpcContextCookieReader`

文件：

```text
group-buy-market-auth-trigger/src/main/java/com/github/chenzm77/auth/trigger/rpc/RpcContextCookieReader.java
```

处理：

```text
不再由 AuthService 解析 Cookie。
Gateway 后续负责解析 Cookie 并注入 RpcContext attachment。
```

可以先保留文件但不再引用，也可以删除。

### 5.2 新增 `RpcAuthContext`

新增文件：

```text
group-buy-market-auth-trigger/src/main/java/com/github/chenzm77/auth/trigger/context/RpcAuthContext.java
```

职责：

```text
从 Dubbo RpcContext attachment 读取 Gateway 透传的上下文。
```

必须提供：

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

缺失必填值时抛：

```java
new AppException(ResponseCode.REFRESH_TOKEN_INVALID.getCode(), ResponseCode.REFRESH_TOKEN_INVALID.getInfo())
```

或：

```java
new AppException(ResponseCode.SESSION_EXPIRED.getCode(), ResponseCode.SESSION_EXPIRED.getInfo())
```

### 5.3 修改 `AuthServiceRpc`

文件：

```text
group-buy-market-auth-trigger/src/main/java/com/github/chenzm77/auth/trigger/rpc/AuthServiceRpc.java
```

改造点：

```text
1. 注入 RpcAuthContext。
2. 删除 RpcContextCookieReader 依赖。
3. 删除 register 方法。
4. login 返回 AuthTokenIssueResultDTO。
5. refresh 从 RpcAuthContext 读取 refreshToken。
6. logout 从 RpcAuthContext 读取 sessionId / refreshToken。
```

目标逻辑：

```java
@Override
public AuthTokenIssueResultDTO login(PhoneCodeAuthRequestDTO request) {
    return authApplicationService.login(request.getPhone(), request.getCode());
}

@Override
public AuthTokenIssueResultDTO refresh() {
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

---

## 6. App 模块改造

### 6.1 删除 Cookie 写入职责

文件：

```text
group-buy-market-auth-app/src/main/java/com/github/chenzm77/auth/app/session/AuthApplicationService.java
```

删除：

```java
@Resource
private CookieWriter cookieWriter;
```

删除所有调用：

```java
cookieWriter.writeLoginCookies(...);
cookieWriter.clearCookies();
```

### 6.2 废弃 Cookie 配置类

以下类不再由 auth-service v2.0 使用：

```text
group-buy-market-auth-app/src/main/java/com/github/chenzm77/auth/app/config/CookieWriter.java
group-buy-market-auth-app/src/main/java/com/github/chenzm77/auth/app/config/CookieProperties.java
```

处理方式：

```text
可以先保留但不注入、不引用；后续 Gateway 实现后迁移 Cookie 配置。
```

### 6.3 修改 ApplicationService 方法

目标方法：

```java
public void sendVerifyCode(String phone)

public AuthTokenIssueResultDTO login(String phone, String code)

public AuthTokenIssueResultDTO refresh(String refreshTokenId)

public void logout(String sessionId, String refreshTokenId)
```

删除：

```java
public AuthSessionResponseDTO register(String phone, String code)
```

### 6.4 DTO 转换

新增转换方法：

```java
private AuthTokenIssueResultDTO toTokenIssueResult(AuthDomainService.SessionCreateResult result)
```

映射：

```text
result.authSession.userId       → user.userId
result.authSession.phone        → user.phone
result.authSession.nickname     → user.nickname
result.authSession.avatar       → user.avatar
result.authSession.role         → user.role
result.authSession.sessionId    → credential.sessionId
result.refreshTokenId           → credential.refreshTokenId
result.sessionTtlSeconds        → credential.sessionTtlSeconds
result.refreshTokenTtlSeconds   → credential.refreshTokenTtlSeconds
```

如果 `AuthSession` 当前没有 phone 字段，则需要补字段或从 `UserPrincipal` 保留到 `AuthSession`。

---

## 7. Domain 模块改造

### 7.1 修改 `AuthDomainService`

文件：

```text
group-buy-market-auth-domain/src/main/java/com/github/chenzm77/auth/domain/session/service/AuthDomainService.java
```

目标接口：

```java
void sendVerifyCode(String phone);

SessionCreateResult loginOrRegister(String phone, String code);

SessionCreateResult refresh(String refreshTokenId);

void logout(String sessionId, String refreshTokenId);
```

删除：

```java
SessionCreateResult login(String phone, String code);
SessionCreateResult register(String phone, String code);
```

也可以对外仍命名为 `login`，但内部语义必须是 login-or-register。

推荐：

```java
SessionCreateResult login(String phone, String code);
```

并在实现中完成自动注册。

### 7.2 修改 `SessionCreateResult`

当前只包含：

```java
AuthSession authSession;
String refreshTokenId;
```

建议增强为：

```java
AuthSession authSession;
String refreshTokenId;
Long sessionTtlSeconds;
Long refreshTokenTtlSeconds;
```

### 7.3 修改 `AuthDomainServiceImpl.login`

文件：

```text
group-buy-market-auth-domain/src/main/java/com/github/chenzm77/auth/domain/session/service/impl/AuthDomainServiceImpl.java
```

目标流程：

```text
1. 构造 PhoneNumber。
2. 校验验证码。
3. userProfileProvider.findByPhone(phone)。
4. 如果用户不存在：userProfileProvider.createByPhone(phone)。
5. 如果 createByPhone 遇到用户已存在并发冲突：再次 findByPhone(phone)。
6. 如果仍然拿不到用户：抛 SYSTEM_ERROR。
7. 校验用户是否禁用。
8. 创建 session。
9. 创建 refreshToken。
10. 保存 session / refreshToken。
11. 返回 SessionCreateResult。
```

### 7.4 删除 `register` 实现

删除：

```java
public SessionCreateResult register(String phone, String code)
```

### 7.5 用户禁用校验

创建 session 前增加：

```text
如果 userPrincipal.status 表示禁用，则抛 USER_BANNED。
```

需要确认 user-service 用户状态常量：

```text
NORMAL = 1
BANNED = 0 或其他
```

按当前 user-service 常量实现。

### 7.6 TTL 配置化

当前硬编码：

```java
private static final long SESSION_TTL_SECONDS = 30 * 60L;
private static final long REFRESH_TOKEN_TTL_SECONDS = 7 * 24 * 60 * 60L;
```

本次可先保留硬编码。

如果顺手改，建议新增配置：

```yaml
auth:
  session:
    ttl-seconds: 1800
    refresh-token-ttl-seconds: 604800
```

但不要让 domain 直接读取配置；可由 app/config 注入配置对象后传递。

---

## 8. Infrastructure 模块改造

### 8.1 修改 PNVS 配置类

文件：

```text
group-buy-market-auth-app/src/main/java/com/github/chenzm77/auth/app/config/AliyunPnvsProperties.java
```

补充字段：

```java
private String signName;
private String templateCode;
private String templateParam;
```

当前 `application.yml` 已有：

```yaml
aliyun:
  pnvs:
    sign-name: 恒创联众
    template-code: 100001
    template-param: {"code":"##code##","min":"5"}
```

### 8.2 修改 `AliyunPnvsSmsVerifyProvider`

文件：

```text
group-buy-market-auth-infrastructure/src/main/java/com/github/chenzm77/auth/infrastructure/adapter/acl/AliyunPnvsSmsVerifyProvider.java
```

改造点：

```text
1. 删除 schemeCode 字段。
2. 修复 template-code @Value 少右花括号问题，或直接删除 @Value。
3. 注入 AliyunPnvsProperties。
4. 使用 signName/templateCode/templateParam。
```

发送验证码时：

```java
request.setPhoneNumber(phoneNumber.getValue());
request.setTemplateCode(properties.getTemplateCode());
request.setTemplateParam(properties.getTemplateParam());
```

签名字段按 SDK 实际方法二选一：

```java
request.setSignName(properties.getSignName());
```

或：

```java
request.setSchemeName(properties.getSignName());
```

校验验证码时：

```java
request.setPhoneNumber(phoneNumber.getValue());
request.setVerifyCode(code);
```

如果 SDK 校验接口要求方案/签名字段，则同样设置：

```java
request.setSchemeName(properties.getSignName());
```

### 8.3 修改 UserService ACL

文件：

```text
group-buy-market-auth-infrastructure/src/main/java/com/github/chenzm77/auth/infrastructure/adapter/acl/UserServiceProfileProvider.java
```

当前 user-api 已更新为直接返回 DTO。

要求：

```text
1. findByPhone(phone) 找不到用户时返回 null。
2. findById(userId) 找不到用户时抛 auth AppException(USER_NOT_FOUND)。
3. createByPhone(phone) 创建成功返回 UserPrincipal。
4. 如果 createByPhone 因用户已存在失败，应重新 queryUserByPhone 并返回 UserPrincipal。
5. 其他 user-service AppException 转换或透传为 auth AppException。
```

并发自动注册推荐封装：

```java
@Override
public UserPrincipal createByPhone(PhoneNumber phoneNumber) {
    try {
        return toPrincipal(userService.createUserByPhone(phoneNumber.getValue()));
    } catch (com.github.chenzm77.user.types.exception.AppException e) {
        if (isUserAlreadyExists(e)) {
            return findByPhone(phoneNumber);
        }
        throw convert(e);
    }
}
```

注意：具体异常类是否会通过 Dubbo 原样传递，需要结合当前 user-service 和 Dubbo 序列化验证。

---

## 9. Types 模块改造

### 9.1 调整 ResponseCode 文案

文件：

```text
group-buy-market-auth-types/src/main/java/com/github/chenzm77/auth/types/enums/ResponseCode.java
```

建议：

```java
USER_NOT_FOUND("1001", "用户不存在")
USER_ALREADY_EXISTS("1003", "用户已存在")
```

保留：

```java
USER_BANNED("1002", "用户已禁用")
VERIFY_CODE_ERROR("3001", "验证码错误")
REFRESH_TOKEN_INVALID("4003", "刷新令牌无效，请重新登录")
SESSION_EXPIRED("4002", "会话已过期")
SYSTEM_ERROR("500", "系统异常")
RPC_CONTEXT_ERROR("5001", "RPC上下文异常")
```

可新增：

```java
UNAUTHORIZED("401", "用户未登录")
```

---

## 10. AuthSession 模型检查

文件：

```text
group-buy-market-auth-domain/src/main/java/com/github/chenzm77/auth/domain/session/model/aggregate/AuthSession.java
```

检查是否包含：

```text
userId
phone
nickname
avatar
role
sessionId
```

如果没有 `phone`，需要补充。

原因：

```text
AuthTokenIssueResultDTO.user.phone 需要返回给 Gateway，Gateway 可选择是否返回给前端。
```

---

## 11. Gateway 后续对接要求

虽然本次不实现 Gateway，但 auth-service 输出必须服务于以下 Gateway 逻辑。

### 11.1 login

```text
Gateway 调 authService.login
  → 拿 AuthTokenIssueResultDTO
  → credential.sessionId 写 HttpOnly session cookie
  → credential.refreshTokenId 写 HttpOnly refresh cookie
  → HTTP response body 只返回 user 信息
```

### 11.2 refresh

```text
Gateway 从 Cookie/Header 取 refreshToken
  → RpcContext attachment 写 x-gbm-refresh-token
  → 调 authService.refresh
  → 写新 Cookie
  → HTTP response body 只返回 user 信息或 null
```

### 11.3 logout

```text
Gateway 从 Cookie/Header 取 sessionId / refreshToken
  → RpcContext attachment 写 x-gbm-session-id / x-gbm-refresh-token
  → 调 authService.logout
  → Gateway 清 Cookie
```

### 11.4 安全要求

```text
AuthCredentialDTO 不允许原样作为 HTTP response body 返回给浏览器。
```

---

## 12. 编译与检查

完成 coding 后执行：

```bash
mvn -pl group-buy-market-auth -am compile -DskipTests
```

如果 auth 依赖最新 user-api，必要时先编译或安装 user：

```bash
mvn -pl group-buy-market-user -am install -DskipTests
```

然后检查 lints：

```text
group-buy-market-auth
```

---

## 13. 最终验收标准

### 13.1 API 验收

```text
IAuthService 不再有 register 方法。
login 返回 AuthTokenIssueResultDTO。
refresh 返回 AuthTokenIssueResultDTO。
logout 返回 void。
```

### 13.2 Cookie 验收

```text
AuthApplicationService 不再引用 CookieWriter。
AuthServiceRpc 不再解析 Cookie。
auth-service 不再写 Set-Cookie attachment。
```

### 13.3 RpcContext 验收

```text
AuthServiceRpc 使用 RpcAuthContext 读取 refreshToken/sessionId。
RpcAuthContext 使用 x-gbm-* key。
```

### 13.4 登录语义验收

```text
手机号验证码正确 + 用户存在 → 登录成功。
手机号验证码正确 + 用户不存在 → 自动创建用户并登录成功。
并发自动创建遇到用户已存在 → 重新查询用户并登录成功。
验证码错误 → VERIFY_CODE_ERROR。
用户禁用 → USER_BANNED。
```

### 13.5 PNVS 验收

```text
AliyunPnvsProperties 包含 signName/templateCode/templateParam。
AliyunPnvsSmsVerifyProvider 不再读取 scheme-code。
发送验证码使用 application.yml 中的 sign-name/template-code/template-param。
```

### 13.6 编译验收

```text
group-buy-market-auth compile success
无新增 linter error
```
