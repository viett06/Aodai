package com.viet.aodai.auth.service;

public interface SendOtpService {
    // false nếu chưa có tài khoản Gmail/Twilio, khi đó không cho khách chọn phương thức này
    boolean isConfigured();

    void sendOtp(String send, String otp);

}
