package com.vault.history;

import com.vault.ApiTest;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class HistoryTest extends ApiTest {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");

    @Test
    void historyIsNewestFirstFromMySide() throws Exception {
        TestUser alice = signup("Alice");
        TestUser bob = signup("Bob");
        topUp(alice, 100_000, newKey());
        send(alice, bob.email(), 25_000, newKey());
        send(bob, alice.email(), 5_000, newKey());

        mvc.perform(get("/api/wallet/transactions").header("Authorization", alice.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalItems").value(3))
                .andExpect(jsonPath("$.items[0].description").value("Received from Bob"))
                .andExpect(jsonPath("$.items[0].amountPaise").value(5_000))
                .andExpect(jsonPath("$.items[0].balanceAfterPaise").value(80_000))
                .andExpect(jsonPath("$.items[1].description").value("Sent to Bob"))
                .andExpect(jsonPath("$.items[1].amountPaise").value(-25_000))
                .andExpect(jsonPath("$.items[2].description").value("Added money"));
    }

    @Test
    void filtersByDirectionAndDate() throws Exception {
        TestUser alice = signup("Alice");
        TestUser bob = signup("Bob");
        topUp(alice, 100_000, newKey());
        send(alice, bob.email(), 1_000, newKey());
        send(alice, bob.email(), 2_000, newKey());

        history(alice, "?direction=out").andExpect(jsonPath("$.totalItems").value(2));
        history(alice, "?direction=in").andExpect(jsonPath("$.totalItems").value(1));
        LocalDate today = LocalDate.now(IST);
        history(alice, "?from=" + today + "&to=" + today).andExpect(jsonPath("$.totalItems").value(3));
        history(alice, "?from=" + today.plusDays(1)).andExpect(jsonPath("$.totalItems").value(0));
        history(alice, "?direction=sideways").andExpect(status().isBadRequest());
        history(alice, "?from=" + today + "&to=" + today.minusDays(1)).andExpect(status().isBadRequest());
    }

    @Test
    void pagesThroughResults() throws Exception {
        TestUser alice = signup("Alice");
        for (int i = 0; i < 5; i++) {
            topUp(alice, 1_000 + i, newKey());
        }
        history(alice, "?page=1&size=2")
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.totalItems").value(5))
                .andExpect(jsonPath("$.totalPages").value(3))
                .andExpect(jsonPath("$.items[0].amountPaise").value(1_002));
        history(alice, "?size=500").andExpect(status().isBadRequest());
    }

    @Test
    void nobodySeesSomeoneElsesHistory() throws Exception {
        TestUser alice = signup("Alice");
        topUp(alice, 1_000, newKey());
        history(signup("Mallory"), "").andExpect(jsonPath("$.totalItems").value(0));
    }

    @Test
    void csvStatementHasBalancesAndDefusesFormulas() throws Exception {
        TestUser alice = signup("Alice");
        TestUser bob = signup("Bob");
        topUp(bob, 50_000, newKey());
        mvc.perform(post("/api/transfers").header("Authorization", bob.bearer()).header("Idempotency-Key", newKey())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"to\":\"%s\",\"amountPaise\":12345,\"note\":\"=HYPERLINK(\\\"http://evil\\\")\"}"
                                .formatted(alice.email())))
                .andExpect(status().isCreated());

        MvcResult result = mvc.perform(get("/api/wallet/statement?month=" + YearMonth.now(IST) + "&format=csv")
                        .header("Authorization", alice.bearer()))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", org.hamcrest.Matchers.containsString("attachment")))
                .andReturn();
        String csv = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(csv).contains("Opening balance,0.00");
        assertThat(csv).contains("Received from Bob");
        assertThat(csv).contains(",123.45,123.45,");                 // credit, then balance
        assertThat(csv).contains("Closing balance,123.45");
        assertThat(csv).contains("\"'=HYPERLINK(\"\"http://evil\"\")\""); // quoted and prefixed, so it stays text
        assertThat(csv).doesNotContain(",=HYPERLINK");
    }

    @Test
    void pdfStatementIsARealPdf() throws Exception {
        TestUser alice = signup("Alice");
        topUp(alice, 10_000, newKey());
        MvcResult result = mvc.perform(get("/api/wallet/statement?month=" + YearMonth.now(IST) + "&format=pdf")
                        .header("Authorization", alice.bearer()))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "application/pdf"))
                .andReturn();
        byte[] pdf = result.getResponse().getContentAsByteArray();
        assertThat(new String(pdf, 0, 5, StandardCharsets.US_ASCII)).isEqualTo("%PDF-");
        assertThat(pdf.length).isGreaterThan(800);
    }

    @Test
    void statementRequestsAreChecked() throws Exception {
        TestUser alice = signup("Alice");
        statement(alice, "?month=" + YearMonth.now(IST).plusMonths(1)).andExpect(status().isBadRequest());
        statement(alice, "?month=november").andExpect(status().isBadRequest());
        statement(alice, "?month=" + YearMonth.now(IST) + "&format=docx").andExpect(status().isBadRequest());
        statement(alice, "?month=2020-01").andExpect(status().isOk()); // an empty month is still a statement
    }

    private org.springframework.test.web.servlet.ResultActions history(TestUser user, String query) throws Exception {
        return mvc.perform(get("/api/wallet/transactions" + query).header("Authorization", user.bearer()));
    }

    private org.springframework.test.web.servlet.ResultActions statement(TestUser user, String query) throws Exception {
        return mvc.perform(get("/api/wallet/statement" + query).header("Authorization", user.bearer()));
    }
}
