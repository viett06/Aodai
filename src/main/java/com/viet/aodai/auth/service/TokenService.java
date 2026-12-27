package com.viet.aodai.auth.service;

import com.viet.aodai.auth.domain.response.AuthResponse;
import com.viet.aodai.user.domain.entity.User;

import java.util.UUID;

public interface TokenService {
    AuthResponse issueTokens(User user);

    String refreshAccessToken(String refreshToken);

    void revoke(String accessToken, String refreshToken);

    void revokeAllRefreshTokens(UUID userId, String reason);

    void deleteExpiredTokens();
}
