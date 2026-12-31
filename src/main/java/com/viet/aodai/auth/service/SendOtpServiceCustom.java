package com.viet.aodai.auth.service;

import com.viet.aodai.auth.domain.enumeration.MfaType;
import com.viet.aodai.core.common.exception.AuthException;
import com.viet.aodai.core.common.exception.OtpNotConfiguredException;
import com.viet.aodai.user.domain.entity.User;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class SendOtpServiceCustom {
//    private SendOtpService sendOtpService;
//
//    public SendOtpServiceCustom(SendOtpService sendOtpService) {
//        this.sendOtpService = sendOtpService;
//    }
//    public void sendOtp(String send, String otp){
//        sendOtpService.sendOtp(send, otp);
//    }
private final Map<String, SendOtpService> otpServices;

    // Các cách nhận mã mà khách đã xác minh và server gửi được
    public List<MfaType> getAvailableTypes(User user) {
        List<MfaType> verified = new ArrayList<>();
        if (user.getEmail() != null && user.isEmailVerified()) {
            verified.add(MfaType.EMAIL);
        }
        if (user.getPhoneNumber() != null && user.isPhoneVerified()) {
            verified.add(MfaType.SMS);
        }
        if (verified.isEmpty()) {
            log.error("User {} has MFA enabled but no verified contact methods!", user.getUsername());
            throw new AuthException("No verified MFA methods available. Please contact support.");
        }

        List<MfaType> available = verified.stream()
                .filter(type -> otpServices.get(type.getBeanName()).isConfigured())
                .toList();
        if (available.isEmpty()) {
            log.error("Cannot send OTP to user {}: set SPRING_MAIL_USERNAME, SPRING_MAIL_PASSWORD (Gmail) "
                    + "or the TWILIO_* variables", user.getUsername());
            throw new OtpNotConfiguredException("Verification codes cannot be sent right now. Please contact support.");
        }
        return available;
    }

    public void sendOtp(MfaType type, String send, String otp) {
        SendOtpService service = otpServices.get(type.getBeanName());

        if (service == null) {
            throw new AuthException("Unsupported MFA type: " + type);
        }

        service.sendOtp(send, otp);
    }

}
