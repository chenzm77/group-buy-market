package com.github.chenzm77.auth.domain.repository;

import com.github.chenzm77.auth.domain.model.aggregate.AuthSession;

public interface AuthSessionRepository {

    void saveSession(AuthSession authSession, long ttlSeconds);

    AuthSession findSession(String sessionId);

    void deleteSession(String sessionId);
}
