package com.vault.payment;

import com.vault.ApiTest;
import com.vault.ledger.LedgerEntryRepository;
import com.vault.wallet.WalletRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class TransferTest extends ApiTest {

    @Autowired
    WalletRepository wallets;

    @Autowired
    LedgerEntryRepository entries;

    @Autowired
    TransactionTemplate tx;

    @Test
    void moneyMovesFromSenderToReceiver() throws Exception {
        TestUser alice = signup("Alice");
        TestUser bob = signup("Bob");
        topUp(alice, 100_000, newKey());

        send(alice, bob.email(), 30_000, newKey())
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.type").value("TRANSFER"))
                .andExpect(jsonPath("$.amountPaise").value(-30_000))
                .andExpect(jsonPath("$.description").value("Sent to Bob"))
                .andExpect(jsonPath("$.balanceAfterPaise").value(70_000));

        assertThat(balanceOf(alice)).isEqualTo(70_000);
        assertThat(balanceOf(bob)).isEqualTo(30_000);
    }

    @Test
    void canSendByPhoneInAnyFormat() throws Exception {
        TestUser alice = signup("Alice");
        TestUser bob = signup("Bob");
        topUp(alice, 10_000, newKey());
        send(alice, "+91 " + bob.phone(), 5_000, newKey()).andExpect(status().isCreated());
        assertThat(balanceOf(bob)).isEqualTo(5_000);
    }

    @Test
    void cannotSendMoreThanTheBalance() throws Exception {
        TestUser alice = signup("Alice");
        TestUser bob = signup("Bob");
        topUp(alice, 10_000, newKey());

        send(alice, bob.email(), 10_001, newKey())
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("insufficient_balance"));
        assertThat(balanceOf(alice)).isEqualTo(10_000);
        assertThat(balanceOf(bob)).isZero();
    }

    @Test
    void badRecipientsAreRefused() throws Exception {
        TestUser alice = signup("Alice");
        topUp(alice, 10_000, newKey());
        send(alice, alice.email(), 100, newKey()).andExpect(status().isBadRequest());
        send(alice, "nobody@nowhere.dev", 100, newKey()).andExpect(status().isNotFound());
    }

    @Test
    void frozenMeansReceiveOnly() throws Exception {
        TestUser alice = signup("Alice");
        TestUser bob = signup("Bob");
        topUp(alice, 20_000, newKey());
        topUp(bob, 20_000, newKey());
        freeze(bob);

        send(bob, alice.email(), 1_000, newKey())
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("account_frozen"));
        topUp(bob, 1_000, newKey()).andExpect(status().isForbidden());
        send(alice, bob.email(), 1_000, newKey()).andExpect(status().isCreated()); // can still receive
        assertThat(balanceOf(bob)).isEqualTo(21_000);
    }

    @Test
    void dailyLimitIsFiftyThousandRupees() throws Exception {
        TestUser alice = signup("Alice");
        TestUser bob = signup("Bob");
        topUp(alice, 10_000_000, newKey()); // Rs 1,00,000

        send(alice, bob.email(), 3_000_000, newKey()).andExpect(status().isCreated()); // Rs 30,000
        send(alice, bob.email(), 2_000_000, newKey()).andExpect(status().isCreated()); // Rs 20,000: exactly at the limit
        send(alice, bob.email(), 100, newKey())
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("limit_exceeded"));
    }

    @Test
    void retriedTransferIsSentOnce() throws Exception {
        TestUser alice = signup("Alice");
        TestUser bob = signup("Bob");
        topUp(alice, 10_000, newKey());
        String key = newKey();
        send(alice, bob.email(), 4_000, key).andExpect(status().isCreated());
        send(alice, bob.email(), 4_000, key).andExpect(status().isOk());
        send(alice, bob.email(), 5_000, key).andExpect(status().isConflict());
        assertThat(balanceOf(bob)).isEqualTo(4_000);
    }

    @Test
    void everyWalletMatchesItsLedgerLines() throws Exception {
        TestUser alice = signup("Alice");
        TestUser bob = signup("Bob");
        topUp(alice, 50_000, newKey());
        send(alice, bob.email(), 12_000, newKey());
        send(bob, alice.email(), 2_000, newKey());

        assertThat(entries.sumOfAllEntries()).isZero();
        for (TestUser user : new TestUser[] {alice, bob}) {
            var wallet = wallets.findByOwnerId(user.id()).orElseThrow();
            assertThat(entries.sumForWallet(wallet.getId())).isEqualTo(wallet.getBalancePaise());
        }
    }

    private void freeze(TestUser user) {
        tx.executeWithoutResult(status -> wallets.findByOwnerId(user.id()).orElseThrow().freeze());
    }
}
