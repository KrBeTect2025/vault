package com.vault.demo;

import com.vault.ApiTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;

import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@TestPropertySource(properties = "vault.demo.enabled=true")
class DemoTest extends ApiTest {

    @Autowired
    DemoSeeder seeder;

    private String login(String email) throws Exception {
        var result = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"login\":\"%s\",\"password\":\"%s\"}".formatted(email, DemoAccounts.PASSWORD)))
                .andExpect(status().isOk())
                .andReturn();
        return "Bearer " + json(result, "$.accessToken");
    }

    @Test
    void theLoginPageIsToldWhichDemoAccountsExist() throws Exception {
        mvc.perform(get("/api/demo"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.enabled").value(true))
                .andExpect(jsonPath("$.password").value(DemoAccounts.PASSWORD))
                .andExpect(jsonPath("$.accounts[*].login", hasItem("priya@vault.demo")))
                .andExpect(jsonPath("$.accounts[*].login", hasItem("admin@vault.demo")));
    }

    @Test
    void demoUsersStartWithMoneyAndHistory() throws Exception {
        String priya = login("priya@vault.demo");
        mvc.perform(get("/api/wallet").header("Authorization", priya))
                .andExpect(jsonPath("$.balancePaise", greaterThan(0)));
        mvc.perform(get("/api/wallet/transactions").header("Authorization", priya))
                .andExpect(jsonPath("$.totalItems", greaterThan(4)));
        mvc.perform(get("/api/admin/ledger-check").header("Authorization", login("admin@vault.demo")))
                .andExpect(jsonPath("$.healthy").value(true));
    }

    @Test
    void theDemoAdminSeesVisitorsContactDetailsMasked() throws Exception {
        TestUser visitor = signup("Visitor");
        String admin = login("admin@vault.demo");
        mvc.perform(get("/api/admin/users?search=visitor").header("Authorization", admin))
                .andExpect(jsonPath("$.totalItems", greaterThan(0)))
                .andExpect(jsonPath("$.items[*].email", everyItem(startsWith("v•••@"))))
                .andExpect(jsonPath("$.items[*].phone", everyItem(startsWith("••••••"))));
        // an exact email can't be used to check whether someone has an account
        mvc.perform(get("/api/admin/users?search=" + visitor.email()).header("Authorization", admin))
                .andExpect(jsonPath("$.totalItems").value(0));
        mvc.perform(get("/api/admin/users?search=priya").header("Authorization", admin))
                .andExpect(jsonPath("$.items[0].email").value("priya@vault.demo"));
    }

    @Test
    void theHourlyResetUnfreezesDemoWallets() throws Exception {
        String admin = login("admin@vault.demo");
        String rahulId = json(mvc.perform(get("/api/admin/users?search=rahul").header("Authorization", admin))
                .andReturn(), "$.items[0].id").toString();
        mvc.perform(post("/api/admin/users/" + rahulId + "/freeze").header("Authorization", admin)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"trying the demo\"}"))
                .andExpect(jsonPath("$.walletStatus").value("FROZEN"));

        seeder.reset();

        mvc.perform(get("/api/admin/users?search=rahul").header("Authorization", admin))
                .andExpect(jsonPath("$.items[0].walletStatus").value("ACTIVE"));
    }
}
