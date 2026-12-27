package com.viet.aodai.auth.service.impl;

import com.viet.aodai.auth.domain.enumeration.AuthStep;
import com.viet.aodai.auth.domain.enumeration.MfaType;
import com.viet.aodai.auth.domain.request.LoginRequest;
import com.viet.aodai.auth.domain.response.AuthResponse;
import com.viet.aodai.auth.domain.security.JwtTokenProvider;
import com.viet.aodai.auth.domain.security.SessionService;
import com.viet.aodai.auth.service.AuthStrategy;
import com.viet.aodai.auth.service.MfaService;
import com.viet.aodai.core.common.exception.AccountIsLocked;
import com.viet.aodai.core.common.exception.AuthException;
import com.viet.aodai.core.common.exception.PassWordErrorException;
import com.viet.aodai.core.common.exception.StatusUserException;
import com.viet.aodai.core.config.PasswordEncoderConfig;
import com.viet.aodai.user.domain.entity.User;
import com.viet.aodai.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Slf4j
@Component
@RequiredArgsConstructor
public class PasswordAuthStrategy implements AuthStrategy {
    private final UserRepository userRepository;
    private final PasswordEncoderConfig passwordEncoderConfig;
    private final SessionService sessionService;
    private final MfaService mfaService;
    private final JwtTokenProvider jwtTokenProvider;

    @Override
    public AuthResponse execute(Object request) {
        LoginRequest loginRequest = (LoginRequest) request;
        log.info("PassWord authentication for username: {}", loginRequest.getUsername());

        User user = userRepository.findUserByUsername(loginRequest.getUsername())
                // cùng một lỗi với sai mật khẩu để không lộ username nào tồn tại
                .orElseThrow(()-> new PassWordErrorException("Invalid credentials"));

        validateAccountStatus(user);

        if (!passwordEncoderConfig.passwordEncoder().matches(loginRequest.getPassword(),user.getPasswordHash())){
            handleFailedLogin(user);
            throw new PassWordErrorException("Invalid credentials");
        }

        user.setLastLogin(LocalDateTime.now());
        resetFailedAttempts(user);


        if (user.isMfaEnabled()) {
            return handleMfaEnabledUser(user);
        } else {
            return handleMfaDisabledUser(user);
        }
    }

    @Override
    public boolean supports(AuthStep step) {
        return step ==AuthStep.PASSWORD_VERIFY;
    }

    @Override
    public AuthStep getStep() {
        return AuthStep.PASSWORD_VERIFY;
    }

    private void validateAccountStatus(User user){
        if (!user.isEnable() || user.isDeleted()) {
            throw new StatusUserException("Account is not active");
        }
        if (!user.isAccountNonLocked()) {
            throw new AccountIsLocked("Account is locked until " + user.getLockedUntil());
        }
    }

    private void handleFailedLogin(User user){
        user.incrementFailedAttempt();
        userRepository.save(user);
    }

    private void resetFailedAttempts(User user){
        user.resetFailedAttempts();
        user.setLastLogin(LocalDateTime.now());
        userRepository.save(user);
    }
    private AuthResponse handMfaRequired(User user, MfaType mfaType){
        // Send OTP to user's preferred method
        mfaService.generateAndSendOtp(user, mfaType);
        return AuthResponse.builder()
                .nextStep(AuthStep.MFA_REQUIRED)
                .message("MFA code has been sent to your registered email/phone")
                .mfaRequired(true)
                .build();
    }

    private List<MfaType> getAvailableAttempts(User user){
        List<MfaType> types = new ArrayList<>();
        if (user.getEmail() !=  null && user.isEmailVerified()){
            types.add(MfaType.EMAIL);
        }
        if (user.getPhoneNumber() != null && user.isPhoneVerified()){
            types.add(MfaType.SMS);
        }
        if (types.isEmpty()){
            log.error("User {} has MFA enabled but no verified contact methods!",
                    user.getUsername());
            throw new AuthException("No verified MFA methods available. Please contact support.");
        }
        return types;
    }

    private AuthResponse handleMfaDisabledUser(User user){
        log.warn("User {} has MFA DISABLED - generating tokens directly (security risk!)",
                user.getUsername());
        String accessToken = jwtTokenProvider.generateAccessToken(user);
        String refreshToken = jwtTokenProvider.generateRefreshToken(user);

        return AuthResponse.builder()
                .nextStep(AuthStep.COMPLETE)
                .message("Login successful")
                .accessToken(accessToken)
                .refreshToken(refreshToken)
                .mfaRequired(false)
                .build();
    }

    private AuthResponse handleMfaEnabledUser(User user){
        log.info("User {} has MFA enabled - proceeding to MFA selection", user.getUsername());

        String sessionToken = sessionService.generateSessionToken(
                user.getUserId(),
                user.getUsername()
        );

        sessionService.updateSessionToken(sessionToken, AuthStep.MFA_REQUIRED, null);

        return AuthResponse.builder()
                .nextStep(AuthStep.MFA_REQUIRED)
                .message("Please select MFA method")
                .sessionToken(sessionToken)
                .mfaRequired(true)
                .availableMfaTypes(getAvailableAttempts(user))
                .build();
    }



}
