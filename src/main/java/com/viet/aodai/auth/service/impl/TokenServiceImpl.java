package com.viet.aodai.auth.service.impl;

import com.viet.aodai.auth.domain.entity.RefreshToken;
import com.viet.aodai.auth.domain.enumeration.AuthStep;
import com.viet.aodai.auth.domain.enumeration.TokenType;
import com.viet.aodai.auth.domain.response.AuthResponse;
import com.viet.aodai.auth.domain.security.JwtTokenProvider;
import com.viet.aodai.auth.repository.InvalidateAccessTokenRepository;
import com.viet.aodai.auth.repository.RefreshTokenRepository;
import com.viet.aodai.auth.service.TokenService;
import com.viet.aodai.core.common.exception.AuthException;
import com.viet.aodai.core.common.exception.InvalidTokenException;
import com.viet.aodai.user.domain.entity.User;
import io.jsonwebtoken.Claims;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Date;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * Database chỉ lưu mã jti của token, không lưu token: lộ database cũng không đăng nhập thay người dùng được.
 */
@Service
@RequiredArgsConstructor
public class TokenServiceImpl implements TokenService {
    private final JwtTokenProvider jwtTokenProvider;
    private final RefreshTokenRepository refreshTokenRepository;
    private final InvalidateAccessTokenRepository invalidateAccessTokenRepository;

    @Override
    @Transactional
    public AuthResponse issueTokens(User user) {
        String accessToken = jwtTokenProvider.generateAccessToken(user);
        String refreshToken = jwtTokenProvider.generateRefreshToken(user);
        Claims claims = jwtTokenProvider.getClaimsFromToken(refreshToken);

        RefreshToken entity = new RefreshToken();
        entity.setToken(claims.getId());
        entity.setUser(user);
        entity.setExpiryDate(toLocalDateTime(claims.getExpiration()));
        refreshTokenRepository.save(entity);

        return AuthResponse.builder()
                .nextStep(AuthStep.COMPLETE)
                .message("Login successful")
                .accessToken(accessToken)
                .refreshToken(refreshToken)
                .mfaRequired(false)
                .build();
    }

    @Override
    @Transactional(readOnly = true)
    public String refreshAccessToken(String refreshToken) {
        User user = parse(refreshToken, TokenType.REFRESH)
                .flatMap(claims -> refreshTokenRepository.findByToken(claims.getId()))
                .filter(RefreshToken::isValid)
                .map(RefreshToken::getUser)
                .filter(owner -> owner.isEnable() && !owner.isDeleted())
                .orElseThrow(() -> new InvalidTokenException("Invalid or expired refresh token"));

        return jwtTokenProvider.generateAccessToken(user);
    }

    // Token sai hoặc đã hết hạn thì không còn gì để thu hồi, đăng xuất vẫn coi là thành công
    @Override
    @Transactional
    public void revoke(String accessToken, String refreshToken) {
        parse(refreshToken, TokenType.REFRESH)
                .ifPresent(claims -> refreshTokenRepository.revoke(claims.getId(), "LOGOUT"));
        parse(accessToken, TokenType.ACCESS)
                .ifPresent(claims -> invalidateAccessTokenRepository.saveInvalidToken(
                        claims.getId(), toLocalDateTime(claims.getExpiration())));
    }

    @Override
    @Transactional
    public void revokeAllRefreshTokens(UUID userId, String reason) {
        refreshTokenRepository.revokeAllByUserId(userId, reason);
    }

    @Override
    @Scheduled(initialDelay = 1, fixedDelay = 1, timeUnit = TimeUnit.HOURS)
    @Transactional
    public void deleteExpiredTokens() {
        refreshTokenRepository.deleteExpired();
        invalidateAccessTokenRepository.deleteExpired();
    }

    private Optional<Claims> parse(String token, TokenType type) {
        if (token == null) {
            return Optional.empty();
        }
        try {
            jwtTokenProvider.validateToken(token);
            Claims claims = jwtTokenProvider.getClaimsFromToken(token);
            boolean usable = claims.getId() != null && type.name().equals(claims.get("type", String.class));
            return usable ? Optional.of(claims) : Optional.empty();
        } catch (AuthException e) {
            return Optional.empty();
        }
    }

    private static LocalDateTime toLocalDateTime(Date date) {
        return LocalDateTime.ofInstant(date.toInstant(), ZoneId.systemDefault());
    }
}
