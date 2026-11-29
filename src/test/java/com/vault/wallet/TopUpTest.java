package com.vault.wallet;

import com.vault.ApiTest;
import com.vault.ledger.LedgerEntryRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class TopUpTest extends ApiTest {

    @Autowired
    LedgerEntryRepository entries;

    @Test
    void newUsersStartWithAnEmptyActiveWallet() throws Exception {
        TestUser alice = signup("Alice");
        mvc.perform(get("/api/wallet").header("Authorization", alice.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balancePaise").value(0))
                .andExpect(jsonPath("$.status").value("ACTIVE"));
    }

    @Test
    void topUpAddsMoneyAndShowsTheNewBalance() throws Exception {
        TestUser bob = signup("Bob");
        topUp(bob, 150_025, newKey())
                .andExpect(status().isCreated())
                .andExpect(header().string("Idempotent-Replayed", "false"))
                .andExpect(jsonPath("$.type").value("TOP_UP"))
                .andExpect(jsonPath("$.amountPaise").value(150_025))
                .andExpect(jsonPath("$.balanceAfterPaise").value(150_025))
                .andExpect(jsonPath("$.description").value("Added money"));
        assertThat(balanceOf(bob)).isEqualTo(150_025);
    }

    @Test
    void retryingWithTheSameKeyDoesNotAddTwice() throws Exception {
        TestUser carol = signup("Carol");
        String key = newKey();
        String firstId = json(topUp(carol, 50_000, key).andReturn(), "$.id");

        topUp(carol, 50_000, key)
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotent-Replayed", "true"))
                .andExpect(jsonPath("$.id").value(firstId));
        assertThat(balanceOf(carol)).isEqualTo(50_000);
    }

    @Test
    void theSameKeyForADifferentAmountIsRefused() throws Exception {
        TestUser dave = signup("Dave");
        String key = newKey();
        topUp(dave, 50_000, key).andExpect(status().isCreated());
        topUp(dave, 70_000, key)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("idempotency_key_reused"));
    }

    @Test
    void keysBelongToOneUserOnly() throws Exception {
        String key = newKey();
        topUp(signup("Erin"), 10_000, key).andExpect(status().isCreated());
        topUp(signup("Fay"), 10_000, key).andExpect(status().isCreated()); // someone else's key is not a replay
    }

    @Test
    void keyAndAmountAreChecked() throws Exception {
        TestUser gus = signup("Gus");
        topUp(gus, 10_000, null).andExpect(status().isBadRequest());
        topUp(gus, 10_000, "short").andExpect(status().isBadRequest());
        topUp(gus, 99, newKey()).andExpect(status().isBadRequest());           // under Rs 1
        topUp(gus, 10_000_001, newKey()).andExpect(status().isBadRequest());   // over Rs 1,00,000
        topUp(gus, 10_000_000, newKey()).andExpect(status().isCreated());      // exactly the cap is fine
    }

    @Test
    void theLedgerAlwaysBalances() throws Exception {
        TestUser hal = signup("Hal");
        topUp(hal, 12_345, newKey());
        topUp(hal, 55_555, newKey());
        assertThat(entries.sumOfAllEntries()).isZero();
    }
}
