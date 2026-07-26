# AuthService v2.0 领域结果对象改造 Coding 计划

## 1. 目标

调整 `AuthDomainService.SessionCreateResult` 的组织方式。

目标结构：

```text
AuthSession：领域内部聚合根
RefreshToken：领域内部实体
SessionIssueResult：domain 返回给 app 的领域结果对象
AuthTokenIssueResultDTO：app 返回给 RPC 的 DTO
```

不再让 `AuthDomainService` 内部类返回 `AuthSession + refreshTokenId`。

---

## 2. 改造范围

涉及文件：

```text
group-buy-market-auth-domain/src/main/java/com/github/chenzm77/auth/domain/session/service/AuthDomainService.java
group-buy-market-auth-domain/src/main/java/com/github/chenzm77/auth/domain/session/service/impl/AuthDomainServiceImpl.java
group-buy-market-auth-app/src/main/java/com/github/chenzm77/auth/app/session/AuthApplicationService.java
```

新增文件：

```text
group-buy-market-auth-domain/src/main/java/com/github/chenzm77/auth/domain/session/model/result/SessionIssueResult.java
```

---

## 3. 新增 `SessionIssueResult`

新增领域结果对象：

```java
package com.github.chenzm77.auth.domain.session.model.result;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SessionIssueResult {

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

---

## 4. 修改 `AuthDomainService`

删除内部类：

```java
class SessionCreateResult { ... }
```

接口返回值改为：

```java
SessionIssueResult login(String phone, String code);

SessionIssueResult refresh(String refreshTokenId);
```

如果当前已经合并登录注册，则不要再保留：

```java
SessionCreateResult register(String phone, String code);
```

最终形态：

```java
public interface AuthDomainService {

    void sendVerifyCode(String phone);

    SessionIssueResult login(String phone, String code);

    SessionIssueResult refresh(String refreshTokenId);

    void logout(String sessionId, String refreshTokenId);
}
```

---

## 5. 修改 `AuthDomainServiceImpl`

### 5.1 返回值替换

将所有：

```java
SessionCreateResult
```

替换为：

```java
SessionIssueResult
```

### 5.2 修改 `createSession`

原逻辑保留：

```text
创建 AuthSession
签发 RefreshToken
保存 session
保存 refreshToken
```

但返回 `SessionIssueResult`。

示例：

```java
private SessionIssueResult createSession(UserPrincipal userPrincipal) {
    AuthSession authSession = AuthSession.create(userPrincipal);
    RefreshToken refreshToken = authSession.issueRefreshToken();

    authSessionRepository.saveSession(authSession, SESSION_TTL_SECONDS);
    authSessionRepository.saveRefreshToken(refreshToken, REFRESH_TOKEN_TTL_SECONDS);

    return SessionIssueResult.builder()
            .userId(authSession.getUserId())
            .phone(authSession.getPhone())
            .nickname(authSession.getNickname())
            .avatar(authSession.getAvatar())
            .role(authSession.getRole())
            .sessionId(authSession.getSessionId())
            .refreshTokenId(refreshToken.getRefreshTokenId())
            .sessionTtlSeconds(SESSION_TTL_SECONDS)
            .refreshTokenTtlSeconds(REFRESH_TOKEN_TTL_SECONDS)
            .build();
}
```

### 5.3 `AuthSession` 不再向 app 层暴露

`AuthSession` 只在 domain 内部使用。

`AuthDomainServiceImpl` 对外只返回：

```java
SessionIssueResult
```

---

## 6. 修改 `AuthApplicationService`

### 6.1 替换返回对象

将：

```java
AuthDomainService.SessionCreateResult result = authDomainService.login(...);
```

改为：

```java
SessionIssueResult result = authDomainService.login(...);
```

refresh 同理。

### 6.2 修改 DTO 转换方法

`toResponse` 不再接收 `AuthSession`。

改为：

```java
private AuthTokenIssueResultDTO toResponse(SessionIssueResult result) {
    return AuthTokenIssueResultDTO.builder()
            .user(AuthUserDTO.builder()
                    .userId(result.getUserId())
                    .phone(result.getPhone())
                    .nickname(result.getNickname())
                    .avatar(result.getAvatar())
                    .role(result.getRole())
                    .build())
            .credential(AuthCredentialDTO.builder()
                    .sessionId(result.getSessionId())
                    .refreshTokenId(result.getRefreshTokenId())
                    .sessionTtlSeconds(result.getSessionTtlSeconds())
                    .refreshTokenTtlSeconds(result.getRefreshTokenTtlSeconds())
                    .build())
            .build();
}
```

按当前 DTO 字段名实际调整。

---

## 7. 删除/清理

删除：

```text
AuthDomainService.SessionCreateResult
```

清理无用 import：

```java
import com.github.chenzm77.auth.domain.session.model.aggregate.AuthSession;
```

如果 app 层已经不再直接使用 `AuthSession`，删除相关 import。

---

## 8. 验收标准

完成后应满足：

```text
1. AuthDomainService 中没有内部类 SessionCreateResult。
2. AuthDomainService.login 返回 SessionIssueResult。
3. AuthDomainService.refresh 返回 SessionIssueResult。
4. AuthApplicationService 不直接依赖 AuthSession。
5. AuthSession 只在 domain 内部使用。
6. AuthTokenIssueResultDTO 仍由 app 层组装。
7. 项目编译通过。
```
