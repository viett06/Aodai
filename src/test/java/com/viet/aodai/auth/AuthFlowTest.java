package com.viet.aodai.auth;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.viet.aodai.auth.domain.security.JwtTokenProvider;
import com.viet.aodai.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Đi qua HTTP thật (cả filter bảo mật) từ đăng ký tới lúc gọi API bằng token. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AuthFlowTest {

    private static final String PASSWORD = "password1";

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired UserRepository users;
    @Autowired JwtTokenProvider tokenProvider;
    @MockitoBean JavaMailSender mailSender;

    private String userId;

    @BeforeEach
    void registerAlice() throws Exception {
        jdbc.update("delete from mfa_otp");
        jdbc.update("delete from refresh_tokens");
        jdbc.update("delete from users");
        userId = body(register("alice", "alice@example.com", PASSWORD, PASSWORD).andExpect(status().isOk()))
                .get("userId").asText();
    }

    @Test
    void registerLoginOtpThenCallApiWithToken() throws Exception {
        JsonNode tokens = body(verifyOtp(sessionWithOtpSent(), lastOtp())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nextStep").value("COMPLETE")));

        getProfile(tokens.get("accessToken").asText())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("alice"))
                .andExpect(jsonPath("$.createdAt").isNotEmpty());
    }

    @Test
    void refreshTokenCannotCallApi() throws Exception {
        JsonNode tokens = body(verifyOtp(sessionWithOtpSent(), lastOtp()).andExpect(status().isOk()));

        getProfile(tokens.get("refreshToken").asText()).andExpect(status().isUnauthorized());
    }

    @Test
    void onlyOwnerAndAdminCanSeeAProfile() throws Exception {
        register("bob", "bob@example.com", PASSWORD, PASSWORD).andExpect(status().isOk());

        getProfile(accessToken("alice")).andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("alice@example.com"));
        String forbidden = getProfile(accessToken("bob")).andExpect(status().isForbidden())
                .andReturn().getResponse().getContentAsString();
        assertThat(forbidden).doesNotContain("alice");

        jdbc.update("update users set role = 'ADMIN' where username = 'bob'");
        getProfile(accessToken("bob")).andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("alice@example.com"));
    }

    @Test
    void ownerUpdatesProfileButNothingElse() throws Exception {
        updateProfile(accessToken("alice"), Map.of("fullName", "Nguyễn Lan", "phoneNumber", "0912345678",
                "address", "12 Hàng Bông", "email", "new@example.com", "role", "ADMIN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.fullName").value("Nguyễn Lan"));

        getProfile(accessToken("alice")).andExpect(jsonPath("$.phoneNumber").value("0912345678"))
                .andExpect(jsonPath("$.address").value("12 Hàng Bông"))
                .andExpect(jsonPath("$.email").value("alice@example.com"))
                .andExpect(jsonPath("$.role").value("CUSTOMER"));
        login("alice", PASSWORD).andExpect(status().isOk());

        // trường không gửi thì được xóa
        updateProfile(accessToken("alice"), Map.of("fullName", "Lan")).andExpect(status().isOk())
                .andExpect(jsonPath("$.phoneNumber").isEmpty());
        updateProfile(accessToken("alice"), Map.of("phoneNumber", "0".repeat(16))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.phoneNumber").isNotEmpty());
    }

    @Test
    void onlyOwnerCanUpdateAProfile() throws Exception {
        register("bob", "bob@example.com", PASSWORD, PASSWORD).andExpect(status().isOk());
        updateProfile(accessToken("bob"), Map.of("fullName", "Bob")).andExpect(status().isForbidden());

        jdbc.update("update users set role = 'ADMIN' where username = 'bob'");
        updateProfile(accessToken("bob"), Map.of("fullName", "Bob")).andExpect(status().isForbidden());
        getProfile(accessToken("alice")).andExpect(jsonPath("$.fullName").isEmpty());
    }

    @Test
    void registerRejectsInvalidData() throws Exception {
        register("bob", "bob@example.com", PASSWORD, "different1").andExpect(status().isBadRequest());
        register("bob", "bob@example.com", "short1", "short1").andExpect(status().isBadRequest());
        register("alice", "other@example.com", PASSWORD, PASSWORD).andExpect(status().isConflict());
        register("bob", "alice@example.com", PASSWORD, PASSWORD).andExpect(status().isConflict());
    }

    @Test
    void wrongPasswordAndUnknownUserLookTheSame() throws Exception {
        String wrongPassword = login("alice", "password2").andExpect(status().isUnauthorized())
                .andReturn().getResponse().getContentAsString();
        String unknownUser = login("nobody", PASSWORD).andExpect(status().isUnauthorized())
                .andReturn().getResponse().getContentAsString();

        assertThat(wrongPassword).isEqualTo(unknownUser);
    }

    @Test
    void bannedUserCannotLogin() throws Exception {
        jdbc.update("update users set status = 'BANNED'");

        login("alice", PASSWORD).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.sessionToken").doesNotExist());
    }

    @Test
    void accountIsLockedAfterFiveWrongPasswords() throws Exception {
        for (int i = 0; i < 5; i++) {
            login("alice", "password2").andExpect(status().isUnauthorized());
        }

        login("alice", PASSWORD).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Account is locked"));
    }

    @Test
    void otpIsInvalidatedAfterFiveWrongAttempts() throws Exception {
        String session = sessionWithOtpSent();
        String otp = lastOtp();
        String wrongOtp = otp.equals("000000") ? "000001" : "000000";

        for (int i = 0; i < 5; i++) {
            verifyOtp(session, wrongOtp).andExpect(status().isBadRequest());
        }

        verifyOtp(session, otp).andExpect(status().isBadRequest());
    }

    @Test
    void expiredOtpIsRejected() throws Exception {
        String session = sessionWithOtpSent();
        jdbc.update("update mfa_otp set expired_at = dateadd('minute', -1, current_timestamp)");

        verifyOtp(session, lastOtp()).andExpect(status().isBadRequest());
    }

    @Test
    void newOtpReplacesTheOldOne() throws Exception {
        sessionWithOtpSent();
        sessionWithOtpSent();

        assertThat(jdbc.queryForObject("select count(*) from mfa_otp", Integer.class)).isEqualTo(1);
    }

    @Test
    void userCanRetryWhenEmailFails() throws Exception {
        String session = body(login("alice", PASSWORD)).get("sessionToken").asText();
        doThrow(new MailSendException("smtp down")).doNothing().when(mailSender).send(any(SimpleMailMessage.class));

        selectEmail(session).andExpect(status().isBadRequest());
        selectEmail(session).andExpect(status().isOk());
    }

    // Twilio chưa cấu hình thì không mời khách nhận mã qua SMS, dù số điện thoại đã xác minh
    @Test
    void onlyConfiguredOtpMethodsAreOffered() throws Exception {
        jdbc.update("update users set phone_number = '0912345678', phone_verified = true");

        JsonNode login = body(login("alice", PASSWORD).andExpect(status().isOk())
                .andExpect(jsonPath("$.availableMfaTypes.length()").value(1))
                .andExpect(jsonPath("$.availableMfaTypes[0]").value("EMAIL")));
        forgotPassword("alice@example.com").andExpect(status().isOk())
                .andExpect(jsonPath("$.availableMfaTypes.length()").value(1));

        postJson("/api/v1/auth/mfa/select",
                Map.of("sessionToken", login.get("sessionToken").asText(), "mfaType", "SMS"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void resetPasswordThenLoginWithTheNewOne() throws Exception {
        String session = forgotPasswordSessionWithOtpSent();
        String otp = lastOtp();

        resetPassword(session, "new-password", otp).andExpect(status().isOk())
                .andExpect(jsonPath("$.nextStep").value("COMPLETE"))
                .andExpect(jsonPath("$.accessToken").isEmpty());

        login("alice", PASSWORD).andExpect(status().isUnauthorized());
        login("alice", "new-password").andExpect(status().isOk());
        resetPassword(session, "other-password", otp).andExpect(status().isBadRequest()); // OTP chỉ dùng một lần
        login("alice", "new-password").andExpect(status().isOk());
    }

    @Test
    void resetPasswordUnlocksTheAccount() throws Exception {
        for (int i = 0; i < 5; i++) {
            login("alice", "password2").andExpect(status().isUnauthorized());
        }
        login("alice", PASSWORD).andExpect(status().isBadRequest());

        resetPassword(forgotPasswordSessionWithOtpSent(), "new-password", lastOtp()).andExpect(status().isOk());

        login("alice", "new-password").andExpect(status().isOk());
    }

    @Test
    void resetPasswordCancelsLoginsStartedWithTheOldPassword() throws Exception {
        String oldLogin = body(login("alice", PASSWORD)).get("sessionToken").asText();

        resetPassword(forgotPasswordSessionWithOtpSent(), "new-password", lastOtp()).andExpect(status().isOk());

        selectEmail(oldLogin).andExpect(status().isBadRequest());
    }

    @Test
    void resetPasswordRevokesOldRefreshTokens() throws Exception {
        JsonNode tokens = body(verifyOtp(sessionWithOtpSent(), lastOtp()).andExpect(status().isOk()));
        Map<String, String> request = Map.of("refreshToken", tokens.get("refreshToken").asText());
        postJson("/api/v1/auth/refresh", request).andExpect(status().isOk());

        resetPassword(forgotPasswordSessionWithOtpSent(), "new-password", lastOtp()).andExpect(status().isOk());

        postJson("/api/v1/auth/refresh", request).andExpect(status().isUnauthorized());
    }

    @Test
    void wrongOtpDoesNotChangeThePassword() throws Exception {
        String session = forgotPasswordSessionWithOtpSent();
        String otp = lastOtp();
        String wrongOtp = otp.equals("000000") ? "000001" : "000000";

        for (int i = 0; i < 5; i++) {
            resetPassword(session, "new-password", wrongOtp).andExpect(status().isBadRequest());
        }

        resetPassword(session, "new-password", otp).andExpect(status().isBadRequest());
        login("alice", PASSWORD).andExpect(status().isOk());
    }

    @Test
    void invalidResetRequestDoesNotUseUpTheOtp() throws Exception {
        String session = forgotPasswordSessionWithOtpSent();
        String otp = lastOtp();

        resetPassword(session, "short", otp).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.newPassword").isNotEmpty());
        resetPassword(session, "new-password", "").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.otpCode").isNotEmpty());
        verifyOtp(session, otp).andExpect(status().isBadRequest()) // không đổi được lấy token đăng nhập
                .andExpect(jsonPath("$.accessToken").doesNotExist());

        resetPassword(session, "new-password", otp).andExpect(status().isOk());
    }

    @Test
    void loginSessionCannotResetPassword() throws Exception {
        resetPassword(sessionWithOtpSent(), "new-password", lastOtp()).andExpect(status().isBadRequest());

        login("alice", PASSWORD).andExpect(status().isOk());
    }

    @Test
    void forgotPasswordNeedsAnActiveAccount() throws Exception {
        forgotPassword("nobody@example.com").andExpect(status().isBadRequest());
        forgotPassword("alice").andExpect(status().isBadRequest()).andExpect(jsonPath("$.email").isNotEmpty());
        jdbc.update("update users set status = 'BANNED'");
        forgotPassword("alice@example.com").andExpect(status().isBadRequest());

        verifyNoInteractions(mailSender);
    }

    @Test
    void forgotPasswordRequestsAreLimitedEvenWhenSentTogether() throws Exception {
        int threads = 8;
        CyclicBarrier start = new CyclicBarrier(threads);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        List<Integer> statuses = new ArrayList<>();
        try {
            List<Future<Integer>> results = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                results.add(pool.submit(() -> {
                    start.await();
                    return forgotPassword("alice@example.com").andReturn().getResponse().getStatus();
                }));
            }
            for (Future<Integer> result : results) {
                statuses.add(result.get());
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(statuses).containsOnly(200, 429);
        assertThat(statuses.stream().filter(status -> status == 200)).hasSize(3);
        login("alice", PASSWORD).andExpect(status().isOk()); // vẫn đăng nhập được bình thường
    }

    // ---------------------------------------------------------------- helpers

    private String sessionWithOtpSent() throws Exception {
        String session = body(login("alice", PASSWORD).andExpect(status().isOk())
                .andExpect(jsonPath("$.nextStep").value("MFA_REQUIRED"))).get("sessionToken").asText();
        selectEmail(session).andExpect(status().isOk());
        return session;
    }

    private String forgotPasswordSessionWithOtpSent() throws Exception {
        String session = body(forgotPassword("alice@example.com").andExpect(status().isOk())
                .andExpect(jsonPath("$.nextStep").value("MFA_REQUIRED"))
                .andExpect(jsonPath("$.availableMfaTypes[0]").value("EMAIL"))).get("sessionToken").asText();
        postJson("/api/v1/auth/forgot-password/select-mfa", Map.of("sessionToken", session, "mfaType", "EMAIL"))
                .andExpect(status().isOk());
        return session;
    }

    private String lastOtp() {
        ArgumentCaptor<SimpleMailMessage> mail = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mailSender, atLeastOnce()).send(mail.capture());
        Matcher otp = Pattern.compile("\\b\\d{6}\\b").matcher(mail.getValue().getText());
        assertThat(otp.find()).isTrue();
        return otp.group();
    }

    private ResultActions register(String username, String email, String password, String confirm) throws Exception {
        return postJson("/user/v1/user", Map.of(
                "username", username, "email", email, "password", password, "confirmPassword", confirm));
    }

    private ResultActions login(String username, String password) throws Exception {
        return postJson("/api/v1/auth/login", Map.of(
                "username", username, "password", password, "deviceFingerprint", "test-device"));
    }

    private ResultActions selectEmail(String session) throws Exception {
        return postJson("/api/v1/auth/mfa/select", Map.of("sessionToken", session, "mfaType", "EMAIL"));
    }

    private ResultActions verifyOtp(String session, String otp) throws Exception {
        return postJson("/api/v1/auth/mfa/verify", Map.of("sessionToken", session, "otpCode", otp));
    }

    private ResultActions forgotPassword(String email) throws Exception {
        return postJson("/api/v1/auth/forgot-password/initiate", Map.of("email", email));
    }

    private ResultActions resetPassword(String session, String newPassword, String otp) throws Exception {
        return postJson("/api/v1/auth/forgot-password/complete", Map.of(
                "sessionToken", session, "newPassword", newPassword, "otpCode", otp));
    }

    private String accessToken(String username) {
        return tokenProvider.generateAccessToken(users.findUserByUsername(username).orElseThrow());
    }

    // Hồ sơ của alice
    private ResultActions getProfile(String token) throws Exception {
        return mvc.perform(get("/user/v1/user/" + userId).header("Authorization", "Bearer " + token));
    }

    private ResultActions updateProfile(String token, Object profile) throws Exception {
        return mvc.perform(put("/user/v1/user/" + userId).header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(profile)));
    }

    private ResultActions postJson(String url, Object payload) throws Exception {
        return mvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(payload)));
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }
}
