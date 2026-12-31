package com.viet.aodai.auth;

import com.twilio.Twilio;
import com.twilio.http.HttpClient;
import com.twilio.http.Request;
import com.twilio.http.Response;
import com.twilio.http.TwilioRestClient;
import com.viet.aodai.auth.domain.enumeration.MfaType;
import com.viet.aodai.auth.service.SendOtpService;
import com.viet.aodai.auth.service.SendOtpServiceCustom;
import com.viet.aodai.auth.service.impl.EmailServiceImpl;
import com.viet.aodai.auth.service.impl.SmsServiceImpl;
import com.viet.aodai.core.common.exception.OtpNotConfiguredException;
import com.viet.aodai.user.domain.entity.User;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Gửi OTP qua Gmail và Twilio: Twilio là server giả, không gửi tin nhắn thật. */
class OtpSenderTest {

    @Test
    void vietnamesePhoneNumbersAreSentInInternationalFormat() {
        List<String> receivers = new ArrayList<>();
        SmsServiceImpl sms = sms("AC123");
        Twilio.setRestClient(new TwilioRestClient.Builder("AC123", "token").httpClient(new HttpClient() {
            @Override
            public Response makeRequest(Request request) {
                receivers.addAll(request.getPostParams().get("To"));
                return new Response("{}", 201);
            }
        }).build());

        for (String phoneNumber : List.of("0912345678", "0912 345 678", "+84912345678", "+996700123456")) {
            sms.sendOtp(phoneNumber, "123456");
        }

        assertThat(receivers).containsExactly("+84912345678", "+84912345678", "+84912345678", "+996700123456");
    }

    @Test
    void onlyConfiguredMethodsAreAvailable() {
        User user = new User();
        user.setEmail("alice@example.com");
        user.setEmailVerified(true);
        user.setPhoneNumber("0912345678");
        user.setPhoneVerified(true);

        assertThat(sender(email("app-password"), sms("AC123")).getAvailableTypes(user))
                .containsExactly(MfaType.EMAIL, MfaType.SMS);
        assertThat(sender(email(""), sms("AC123")).getAvailableTypes(user)).containsExactly(MfaType.SMS);
        assertThatThrownBy(() -> sender(email(""), sms("")).getAvailableTypes(user))
                .isInstanceOf(OtpNotConfiguredException.class);
    }

    private static SendOtpServiceCustom sender(SendOtpService email, SendOtpService sms) {
        return new SendOtpServiceCustom(Map.of(MfaType.EMAIL.getBeanName(), email, MfaType.SMS.getBeanName(), sms));
    }

    private static EmailServiceImpl email(String password) {
        EmailServiceImpl email = new EmailServiceImpl(null);
        ReflectionTestUtils.setField(email, "fromEmail", "shop@example.com");
        ReflectionTestUtils.setField(email, "password", password);
        return email;
    }

    private static SmsServiceImpl sms(String accountSid) {
        SmsServiceImpl sms = new SmsServiceImpl();
        ReflectionTestUtils.setField(sms, "accountSid", accountSid);
        ReflectionTestUtils.setField(sms, "authToken", "token");
        ReflectionTestUtils.setField(sms, "fromNumber", "+15005550006");
        return sms;
    }
}
