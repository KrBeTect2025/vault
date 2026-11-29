package com.vault.admin;

import com.vault.ApiTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AdminTest extends ApiTest {

    private String admin;

    @BeforeEach
    void logInAsAdmin() throws Exception {
        var result = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"login\":\"admin@vault.test\",\"password\":\"admin-password-123\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.role").value("ADMIN"))
                .andReturn();
        admin = "Bearer " + json(result, "$.accessToken");
    }

    @Test
    void ordinaryUsersCannotUseAdminEndpoints() throws Exception {
        TestUser alice = signup("Alice");
        mvc.perform(get("/api/admin/users").header("Authorization", alice.bearer())).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/users")).andExpect(status().isUnauthorized());
    }

    @Test
    void adminFindsUsersWithTheirBalances() throws Exception {
        TestUser bob = signup("Bob");
        topUp(bob, 7_700, newKey());
        mvc.perform(get("/api/admin/users?search=" + bob.email()).header("Authorization", admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalItems").value(1))
                .andExpect(jsonPath("$.items[0].balancePaise").value(7_700))
                .andExpect(jsonPath("$.items[0].walletStatus").value("ACTIVE"));
    }

    @Test
    void freezeNeedsAReasonAndIsAudited() throws Exception {
        TestUser carol = signup("Carol");
        TestUser dave = signup("Dave");
        topUp(carol, 10_000, newKey());

        reason(carol, "freeze", "").andExpect(status().isBadRequest());
        reason(carol, "freeze", "suspicious activity reported")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.walletStatus").value("FROZEN"));
        send(carol, dave.email(), 1_000, newKey()).andExpect(status().isForbidden());

        reason(carol, "unfreeze", "checked with the customer").andExpect(jsonPath("$.walletStatus").value("ACTIVE"));
        send(carol, dave.email(), 1_000, newKey()).andExpect(status().isCreated());

        mvc.perform(get("/api/admin/audit?userId=" + carol.id()).header("Authorization", admin))
                .andExpect(jsonPath("$.items[*].action", hasItem("WALLET_FROZEN")))
                .andExpect(jsonPath("$.items[*].action", hasItem("WALLET_UNFROZEN")))
                .andExpect(jsonPath("$.items[*].details", hasItem("suspicious activity reported")))
                .andExpect(jsonPath("$.items[0].action").value("TRANSFER"));
    }

    @Test
    void failedLoginsAreAuditedEvenThoughTheLoginFails() throws Exception {
        TestUser erin = signup("Erin");
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"login\":\"%s\",\"password\":\"guessing\"}".formatted(erin.email())))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/audit?userId=" + erin.id()).header("Authorization", admin))
                .andExpect(jsonPath("$.items[0].action").value("LOGIN_FAILED"))
                .andExpect(jsonPath("$.items[0].details").value("wrong password"));
    }

    @Test
    void ledgerCheckFindsNothingWrong() throws Exception {
        TestUser fay = signup("Fay");
        TestUser gus = signup("Gus");
        topUp(fay, 99_999, newKey());
        send(fay, gus.email(), 33_333, newKey());
        mvc.perform(get("/api/admin/ledger-check").header("Authorization", admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.healthy").value(true))
                .andExpect(jsonPath("$.sumOfAllEntriesPaise").value(0))
                .andExpect(jsonPath("$.mismatches").isEmpty());
    }

    private ResultActions reason(TestUser user, String action, String reason) throws Exception {
        return mvc.perform(post("/api/admin/users/" + user.id() + "/" + action).header("Authorization", admin)
                .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"" + reason + "\"}"));
    }
}
