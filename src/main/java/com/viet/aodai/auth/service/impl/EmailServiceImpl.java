package com.viet.aodai.auth.service.impl;

import com.viet.aodai.auth.service.SendOtpService;
import com.viet.aodai.core.common.exception.AuthException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;

@Slf4j
@Service("emailOtpService")
@RequiredArgsConstructor
public class EmailServiceImpl implements SendOtpService {

    private final JavaMailSender mailSender;

    @Value("${spring.mail.username}")
    private String fromEmail;

    @Value("${spring.mail.password}")
    private String password;

    @Override
    public boolean isConfigured() {
        return !fromEmail.isBlank() && !password.isBlank();
    }

    @Override
    public void sendOtp(String email, String otp) {
        try{
            SimpleMailMessage message = new SimpleMailMessage();
            message.setFrom(fromEmail);
            message.setTo(email);
            message.setSubject("Your OTP code");
            message.setText("Your OTP code is: " + otp + "\nThis code will expire in 5 minutes.");
            mailSender.send(message);
        }
        catch (MailException e){
            log.error("Failed to send OTP via Email", e);
            throw new AuthException("Failed to send OTP via Email");
        }
    }
}
