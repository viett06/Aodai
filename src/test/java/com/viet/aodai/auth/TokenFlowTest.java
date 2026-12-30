package com.viet.aodai.auth;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.viet.aodai.auth.service.TokenService;
import com.viet.aodai.user.domain.entity.User;
import com.viet.aodai.user.domain.enumeration.UserRole;
import com.viet.aodai.user.domain.enumeration.UserStatus;
import com.viet.aodai.user.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Refresh token và đăng xuất qua HTTP. Alice tắt MFA để đăng nhập là có token ngay. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class TokenFlowTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired UserRepository users;
    @Autowired PasswordEncoder passwordEncoder;
    @Autowired TokenService tokenService;

    @BeforeEach
    void createAlice() {
        cleanUp();
        User alice = new User();
        alice.setUsername("alice");
        alice.setEmail("alice@example.com");
        alice.setPasswordHash(passwordEncoder.encode("password1"));
        alice.setRole(UserRole.CUSTOMER);
        alice.setStatus(UserStatus.ACTIVE);
        users.save(alice);
    }

    @AfterEach
    void cleanUp() {
        for (String table : List.of("invalidate_tokens", "refresh_tokens", "order_history", "order_items",
                "payments", "shipments", "orders", "cart_items", "carts", "users")) {
            jdbc.update("delete from " + table);
        }
    }

    @Test
    void refreshReturnsAnAccessTokenThatWorks() throws Exception {
        String refreshToken = login().refresh();

        String accessToken = body(refresh(refreshToken).andExpect(status().isOk())).get("accessToken").asText();

        callApi(accessToken).andExpect(status().isOk());
        refresh(refreshToken).andExpect(status().isOk()); // dùng được nhiều lần tới khi hết hạn
    }

    @Test
    void refreshWorksWhenTheOldAccessTokenIsStillAttached() throws Exception {
        send(post("/api/v1/auth/refresh"), "expired-token", Map.of("refreshToken", login().refresh()))
                .andExpect(status().isOk());
    }

    @Test
    void invalidRefreshTokensAreRejected() throws Exception {
        Tokens tokens = login();

        refresh("not-a-token").andExpect(status().isUnauthorized());
        refresh(tokens.access()).andExpect(status().isUnauthorized());
        refresh("").andExpect(status().isBadRequest());
        jdbc.update("update refresh_tokens set expiry_date = dateadd('minute', -1, current_timestamp)");
        refresh(tokens.refresh()).andExpect(status().isUnauthorized());
    }

    @Test
    void bannedUserCannotRefresh() throws Exception {
        String refreshToken = login().refresh();
        jdbc.update("update users set status = 'BANNED'");

        refresh(refreshToken).andExpect(status().isUnauthorized());
    }

    @Test
    void logoutRevokesOnlyThisDevice() throws Exception {
        Tokens phone = login();
        Tokens laptop = login();

        logout(phone.access(), phone.refresh()).andExpect(status().isOk());

        callApi(phone.access()).andExpect(status().isUnauthorized());
        refresh(phone.refresh()).andExpect(status().isUnauthorized());
        callApi(laptop.access()).andExpect(status().isOk());
        refresh(laptop.refresh()).andExpect(status().isOk());
        logout(phone.access(), phone.refresh()).andExpect(status().isOk()); // bấm lại không lỗi
    }

    @Test
    void logoutWorksWithoutAValidAccessToken() throws Exception {
        String first = login().refresh();
        String second = login().refresh();

        logout("expired-token", first).andExpect(status().isOk());
        logout(null, second).andExpect(status().isOk());

        refresh(first).andExpect(status().isUnauthorized());
        refresh(second).andExpect(status().isUnauthorized());
    }

    @Test
    void onlyExpiredTokensAreCleanedUp() throws Exception {
        Tokens old = login();
        logout(old.access(), old.refresh());
        jdbc.update("update refresh_tokens set expiry_date = dateadd('minute', -1, current_timestamp)");
        jdbc.update("update invalidate_tokens set expired_at = dateadd('minute', -1, current_timestamp)");
        Tokens current = login();
        Tokens loggedOut = login();
        logout(loggedOut.access(), loggedOut.refresh());

        tokenService.deleteExpiredTokens();

        assertThat(count("refresh_tokens")).isEqualTo(2);
        assertThat(count("invalidate_tokens")).isEqualTo(1);
        refresh(current.refresh()).andExpect(status().isOk());
        callApi(loggedOut.access()).andExpect(status().isUnauthorized());
    }

    // ---------------------------------------------------------------- helpers

    private record Tokens(String access, String refresh) {}

    private Tokens login() throws Exception {
        JsonNode response = body(send(post("/api/v1/auth/login"), null,
                Map.of("username", "alice", "password", "password1", "deviceFingerprint", "test-device"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.nextStep").value("COMPLETE")));
        return new Tokens(response.get("accessToken").asText(), response.get("refreshToken").asText());
    }

    private ResultActions refresh(String refreshToken) throws Exception {
        return send(post("/api/v1/auth/refresh"), null, Map.of("refreshToken", refreshToken));
    }

    private ResultActions logout(String accessToken, String refreshToken) throws Exception {
        return send(post("/api/v1/auth/logout"), accessToken, Map.of("refreshToken", refreshToken));
    }

    private ResultActions callApi(String accessToken) throws Exception {
        return send(get("/api/v1/cart"), accessToken, null);
    }

    private ResultActions send(MockHttpServletRequestBuilder request, String accessToken, Object body) throws Exception {
        if (accessToken != null) {
            request.header("Authorization", "Bearer " + accessToken);
        }
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        }
        return mvc.perform(request);
    }

    private JsonNode body(ResultActions result) throws Exception {
        return json.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private int count(String table) {
        return jdbc.queryForObject("select count(*) from " + table, Integer.class);
    }
}
