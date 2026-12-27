package com.viet.aodai.auth.service.impl;

import com.twilio.Twilio;
import com.twilio.exception.TwilioException;
import com.twilio.rest.api.v2010.account.Message;
import com.twilio.type.PhoneNumber;
import com.viet.aodai.auth.service.SendOtpService;
import com.viet.aodai.core.common.exception.AuthException;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Slf4j
@Service("smsOtpService")
public class SmsServiceImpl implements SendOtpService {

    @Value("${twilio.account-sid}")
    private String accountSid;

    @Value("${twilio.auth-token}")
    private String authToken;

    @Value("${twilio.from-number}")
    private String fromNumber;

    @PostConstruct
    void init() {
        Twilio.init(accountSid, authToken);
    }

    @Override
    public void sendOtp(String phoneNumber, String otp) {
        try {
            Message.creator(
                    new PhoneNumber(phoneNumber),
                    new PhoneNumber(fromNumber),
                    "Your OTP code is: " + otp
            ).create();
        } catch (TwilioException e) {
            log.error("Failed to send OTP via SMS", e);
            throw new AuthException("Failed to send OTP via SMS");
        }

    }
}
