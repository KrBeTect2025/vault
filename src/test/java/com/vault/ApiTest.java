package com.vault;

import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.concurrent.atomic.AtomicInteger;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Base class for HTTP-level tests: the whole app against a real PostgreSQL.
 * Every test makes fresh users (unique email and phone), so tests never share data.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
public abstract class ApiTest {

    private static final AtomicInteger NEXT = new AtomicInteger((int) (System.nanoTime() % 1_000_000));

    @Autowired
    protected MockMvc mvc;

    /** A signed-up user: their ids, contacts, access token and refresh cookie. */
    public record TestUser(long id, String email, String phone, String password, String accessToken, Cookie refresh) {
        public String bearer() {
            return "Bearer " + accessToken;
        }
    }

    protected TestUser signup(String name) throws Exception {
        int n = NEXT.incrementAndGet();
        String email = name.toLowerCase() + n + "@test.dev";
        String phone = "9" + String.format("%09d", n % 1_000_000_000);
        String password = "secret-pass-1";
        MvcResult result = mvc.perform(post("/api/auth/signup")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"fullName":"%s","email":"%s","phone":"%s","password":"%s"}
                                """.formatted(name, email, phone, password)))
                .andReturn();
        if (result.getResponse().getStatus() != 201) {
            throw new AssertionError("signup failed: " + result.getResponse().getContentAsString());
        }
        return new TestUser(((Number) json(result, "$.user.id")).longValue(), email, phone, password,
                json(result, "$.accessToken"), result.getResponse().getCookie("vault_refresh"));
    }

    protected org.springframework.test.web.servlet.ResultActions topUp(TestUser user, long paise, String key) throws Exception {
        var request = post("/api/wallet/top-ups")
                .header("Authorization", user.bearer())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"amountPaise\":" + paise + "}");
        if (key != null) {
            request.header("Idempotency-Key", key);
        }
        return mvc.perform(request);
    }

    protected org.springframework.test.web.servlet.ResultActions send(TestUser from, String to, long paise, String key)
            throws Exception {
        return mvc.perform(post("/api/transfers")
                .header("Authorization", from.bearer())
                .header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"to\":\"%s\",\"amountPaise\":%d,\"note\":\"test\"}".formatted(to, paise)));
    }

    protected long balanceOf(TestUser user) throws Exception {
        MvcResult result = mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .get("/api/wallet").header("Authorization", user.bearer())).andReturn();
        return ((Number) json(result, "$.balancePaise")).longValue();
    }

    protected static String newKey() {
        return java.util.UUID.randomUUID().toString();
    }

    @SuppressWarnings("unchecked")
    protected static <T> T json(MvcResult result, String path) throws Exception {
        return (T) JsonPath.read(result.getResponse().getContentAsString(), path);
    }
}
