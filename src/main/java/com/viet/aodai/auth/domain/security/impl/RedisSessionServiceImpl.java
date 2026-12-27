package com.viet.aodai.auth.domain.security.impl;

import com.viet.aodai.auth.domain.dto.PendingAuthSession;
import com.viet.aodai.auth.domain.enumeration.AuthStep;
import com.viet.aodai.auth.domain.enumeration.MfaType;
import com.viet.aodai.auth.domain.security.SessionService;
import com.viet.aodai.core.common.exception.TooManyRequestsException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

@Slf4j
@Service
@RequiredArgsConstructor
public class RedisSessionServiceImpl implements SessionService {

    // Mỗi phiên chỉ gửi một OTP và cho nhập sai 5 lần, nên giới hạn số phiên cũng là
    // giới hạn số email gửi đi và số lần đoán OTP
    private static final int MAX_FORGOT_PASSWORD_SESSIONS = 3;

    private final Map<String, PendingAuthSession> sessions = new ConcurrentHashMap<>();

    private final Map<String, Set<String>> userSessionsIndex = new ConcurrentHashMap<>();

    @Override
    public String generateSessionToken(UUID userId, String username) {
        return createSession(userId, username, false);
    }

    // synchronized: đếm và tạo phiên phải liền nhau, nếu không gửi nhiều request cùng lúc sẽ vượt giới hạn
    @Override
    public synchronized String generateForgotPasswordToken(UUID userId, String username) {
        cleanupExpiredSession();

        long activeSessions = sessions.values().stream()
                .filter(session -> session.isForgotPassword() && session.getUserId().equals(userId))
                .count();
        if (activeSessions >= MAX_FORGOT_PASSWORD_SESSIONS) {
            throw new TooManyRequestsException("Too many password reset requests, please try again in 10 minutes");
        }

        return createSession(userId, username, true);
    }

    private String createSession(UUID userId, String username, boolean forgotPassword) {
        String sessionToken = UUID.randomUUID().toString();

        PendingAuthSession session = PendingAuthSession.builder()
                .userId(userId)
                .username(username)
                .currentStep(AuthStep.PASSWORD_VERIFY)
                .createdAt(LocalDateTime.now())
                .expiresAt(LocalDateTime.now().plusMinutes(10)) // phải dài hơn thời hạn OTP (5 phút)
                .otpSent(false)
                .isForgotPassword(forgotPassword)
                .build();
        sessions.put(sessionToken,session);

        // computeIfAbsent always return Set<String>
        userSessionsIndex.computeIfAbsent(userId.toString(), k -> ConcurrentHashMap.newKeySet()).add(sessionToken);

        return sessionToken;

    }

    //get session and validate
    @Override
    public Optional<PendingAuthSession> getSession(String sessionToken) {
        PendingAuthSession session = sessions.get(sessionToken);

        if (session == null){
            return Optional.empty();
        }

        if (session.getExpiresAt().isBefore(LocalDateTime.now())){
            invalidateSession(sessionToken);
            return Optional.empty();
        }
        return Optional.of(session);
    }

    @Override
    public void updateSessionToken(String sessionToken, AuthStep newStep, MfaType mfaType) {
        PendingAuthSession session = sessions.get(sessionToken);
        if (session != null){
            session.setCurrentStep(newStep);
            if (mfaType != null){
                session.setSelectedMfaType(mfaType);
            }
        }

    }

    // hide otp sended
    @Override
    public void markOtpSent(String sessionToken) {
        PendingAuthSession session = sessions.get(sessionToken);
        if (session != null) {
            session.setOtpSent(true);
        }

    }

    @Override
    public void invalidateSession(String sessionToken) {
        PendingAuthSession session = sessions.remove(sessionToken);
        if (session != null){
            Set<String> userSessions = userSessionsIndex.get(session.getUserId().toString());
            if (userSessions != null){
                userSessions.remove(sessionToken);
            }
        }
    }

    @Override
    public void invalidateAllUserSessions(UUID userId) {
        Set<String> userSessions = userSessionsIndex.remove(userId.toString());
        if (userSessions != null){
            userSessions.forEach(sessions::remove);
        }

    }

    // clean periodic
    @Override
    @Scheduled(initialDelay = 10, fixedDelay = 10, timeUnit = TimeUnit.MINUTES)
    public void cleanupExpiredSession() {
        LocalDateTime now = LocalDateTime.now();
        sessions.forEach((sessionToken, session) -> {
            if (session.getExpiresAt().isBefore(now)) {
                invalidateSession(sessionToken);
            }
        });
    }
}
