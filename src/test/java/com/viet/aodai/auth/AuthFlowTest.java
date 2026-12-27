package com.viet.aodai.auth;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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

import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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
    @MockitoBean JavaMailSender mailSender;

    private String userId;

    @BeforeEach
    void registerAlice() throws Exception {
        jdbc.update("delete from mfa_otp");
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

    @Test
    void forgotPasswordSessionDoesNotReturnTokens() throws Exception {
        String session = body(postJson("/api/v1/auth/forgot-password/initiate", Map.of("email", "alice"))
                .andExpect(status().isOk())).get("sessionToken").asText();
        selectEmail(session).andExpect(status().isOk());

        JsonNode response = body(verifyOtp(session, lastOtp()));

        assertThat(response.path("accessToken").asText("null")).isEqualTo("null");
    }

    // ---------------------------------------------------------------- helpers

    private String sessionWithOtpSent() throws Exception {
        String session = body(login("alice", PASSWORD).andExpect(status().isOk())
                .andExpect(jsonPath("$.nextStep").value("MFA_REQUIRED"))).get("sessionToken").asText();
        selectEmail(session).andExpect(status().isOk());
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

    private ResultActions getProfile(String token) throws Exception {
        return mvc.perform(get("/user/v1/user/" + userId).header("Authorization", "Bearer " + token));
    }

    private ResultActions postJson(String url, Object payload) throws Exception {
        return mvc.perform(post(url).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(payload)));
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }
}
