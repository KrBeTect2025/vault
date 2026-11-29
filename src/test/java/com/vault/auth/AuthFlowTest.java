package com.vault.auth;

import com.vault.ApiTest;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AuthFlowTest extends ApiTest {

    @Test
    void signupGivesAWorkingAccessToken() throws Exception {
        TestUser alice = signup("Alice");
        mvc.perform(get("/api/me").header("Authorization", alice.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(alice.email()))
                .andExpect(jsonPath("$.role").value("USER"))
                .andExpect(jsonPath("$.passwordHash").doesNotExist());
    }

    @Test
    void refreshCookieIsLockedDown() throws Exception {
        Cookie cookie = signup("Bob").refresh();
        assertThat(cookie.isHttpOnly()).isTrue();
        assertThat(cookie.getSecure()).isTrue();
        assertThat(cookie.getPath()).isEqualTo("/api/auth");
        assertThat(cookie.getAttribute("SameSite")).isEqualTo("Strict");
    }

    @Test
    void noTokenOrBadTokenIsRejected() throws Exception {
        mvc.perform(get("/api/me")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/me").header("Authorization", "Bearer not.a.jwt")).andExpect(status().isUnauthorized());
    }

    @Test
    void duplicateEmailOrPhoneIsAConflict() throws Exception {
        TestUser carol = signup("Carol");
        signupRaw("Other", carol.email().toUpperCase(), "9000000001")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("email_taken"));
        signupRaw("Other", "fresh-" + carol.email(), "+91 " + carol.phone())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("phone_taken"));
    }

    @Test
    void invalidSignupListsTheBadFields() throws Exception {
        signupRaw("X", "not-an-email", "12345")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("validation_failed"))
                .andExpect(jsonPath("$.fields.fullName").exists())
                .andExpect(jsonPath("$.fields.email").exists());
    }

    @Test
    void loginWorksWithEmailOrPhone() throws Exception {
        TestUser dave = signup("Dave");
        login(dave.email(), dave.password()).andExpect(status().isOk());
        login("+91-" + dave.phone(), dave.password()).andExpect(status().isOk());
        login(dave.email(), "wrong-password")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("invalid_credentials"));
    }

    @Test
    void refreshRotatesAndAReusedTokenSignsOutEverywhere() throws Exception {
        Cookie first = signup("Erin").refresh();

        MvcResult rotated = mvc.perform(post("/api/auth/refresh").cookie(first))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").exists())
                .andReturn();
        Cookie second = rotated.getResponse().getCookie("vault_refresh");
        assertThat(second.getValue()).isNotEqualTo(first.getValue());

        // Someone replays the old token: it is refused, and the new one dies with it.
        mvc.perform(post("/api/auth/refresh").cookie(first))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("invalid_refresh_token"));
        mvc.perform(post("/api/auth/refresh").cookie(second)).andExpect(status().isUnauthorized());
    }

    @Test
    void logoutKillsTheRefreshToken() throws Exception {
        Cookie cookie = signup("Frank").refresh();
        MvcResult out = mvc.perform(post("/api/auth/logout").cookie(cookie))
                .andExpect(status().isNoContent())
                .andReturn();
        assertThat(out.getResponse().getCookie("vault_refresh").getMaxAge()).isZero();
        mvc.perform(post("/api/auth/refresh").cookie(cookie)).andExpect(status().isUnauthorized());
    }

    @Test
    void aLoggedOutTokenIsRefusedWithoutATheftAlarm(@org.springframework.beans.factory.annotation.Autowired
                                                    com.vault.audit.AuditEventRepository audit) throws Exception {
        TestUser gina = signup("Gina");
        mvc.perform(post("/api/auth/logout").cookie(gina.refresh())).andExpect(status().isNoContent());
        // e.g. the tab reloaded before the browser deleted the cookie
        mvc.perform(post("/api/auth/refresh").cookie(gina.refresh()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value("this session has ended; please log in again"));
        assertThat(audit.findAll()).noneMatch(e -> java.util.Objects.equals(gina.id(), e.getTargetUserId())
                && e.getAction() == com.vault.audit.AuditAction.REFRESH_TOKEN_REUSED);
    }

    private org.springframework.test.web.servlet.ResultActions signupRaw(String name, String email, String phone) throws Exception {
        return mvc.perform(post("/api/auth/signup").contentType(MediaType.APPLICATION_JSON).content("""
                {"fullName":"%s","email":"%s","phone":"%s","password":"long-enough-1"}
                """.formatted(name, email, phone)));
    }

    private org.springframework.test.web.servlet.ResultActions login(String login, String password) throws Exception {
        return mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content("""
                {"login":"%s","password":"%s"}
                """.formatted(login, password)));
    }
}
