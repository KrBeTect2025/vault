package com.vault.payment;

import com.vault.ApiTest;
import com.vault.common.Errors;
import com.vault.ledger.LedgerEntryRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Many payments at the same instant. Every task waits on one latch, so they really
 * do hit the database together. Without row locks these tests fail: two threads read
 * the same balance, both subtract, one update is lost, and money appears from nowhere.
 */
class ConcurrencyTest extends ApiTest {

    @Autowired
    PaymentService payments;

    @Autowired
    LedgerEntryRepository entries;

    @Test
    void hundredPaymentsAtOnceNeverOverdraw() throws Exception {
        TestUser alice = signup("Alice");
        TestUser bob = signup("Bob");
        topUp(alice, 250_000, newKey()); // Rs 2,500: room for exactly 25 payments of Rs 100

        Map<String, Integer> outcomes = runTogether(100,
                i -> () -> payments.transfer(alice.id(), bob.email(), 10_000, null, newKey()));

        assertThat(outcomes.get("ok")).isEqualTo(25);
        assertThat(outcomes.get("insufficient_balance")).isEqualTo(75);
        assertThat(balanceOf(alice)).isZero();
        assertThat(balanceOf(bob)).isEqualTo(250_000);
        assertThat(entries.sumOfAllEntries()).isZero();
    }

    @Test
    void paymentsBothWaysDoNotDeadlock() throws Exception {
        TestUser alice = signup("Alice");
        TestUser bob = signup("Bob");
        topUp(alice, 1_000_000, newKey());
        topUp(bob, 1_000_000, newKey());

        // Half the tasks pay A->B, half B->A. Locking "sender first" would deadlock here;
        // locking in wallet-id order does not.
        Map<String, Integer> outcomes = runTogether(60, i -> i % 2 == 0
                ? () -> payments.transfer(alice.id(), bob.email(), 1_000, null, newKey())
                : () -> payments.transfer(bob.id(), alice.email(), 1_000, null, newKey()));

        assertThat(outcomes).containsOnlyKeys("ok");
        assertThat(balanceOf(alice) + balanceOf(bob)).isEqualTo(2_000_000);
        assertThat(balanceOf(alice)).isEqualTo(1_000_000); // 30 each way cancel out
    }

    @Test
    void theSameKeyFromManyThreadsPaysOnce() throws Exception {
        TestUser alice = signup("Alice");
        TestUser bob = signup("Bob");
        topUp(alice, 100_000, newKey());
        String key = newKey();
        List<UUID> ids = new ArrayList<>();

        Map<String, Integer> outcomes = runTogether(20, i -> () -> {
            UUID id = payments.transfer(alice.id(), bob.email(), 10_000, null, key).transaction().id();
            synchronized (ids) {
                ids.add(id);
            }
            return null;
        });

        assertThat(outcomes.get("ok")).isEqualTo(20);       // every caller gets an answer...
        assertThat(ids).containsOnly(ids.get(0));             // ...and it is the same transaction
        assertThat(balanceOf(bob)).isEqualTo(10_000);         // paid exactly once
    }

    @Test
    void theDailyLimitHoldsUnderARace() throws Exception {
        TestUser alice = signup("Alice");
        TestUser bob = signup("Bob");
        topUp(alice, 10_000_000, newKey()); // Rs 1,00,000

        Map<String, Integer> outcomes = runTogether(20,  // 20 x Rs 5,000 = Rs 1,00,000 tried, limit Rs 50,000
                i -> () -> payments.transfer(alice.id(), bob.email(), 500_000, null, newKey()));

        assertThat(outcomes.get("ok")).isEqualTo(10);
        assertThat(outcomes.get("limit_exceeded")).isEqualTo(10);
        assertThat(balanceOf(bob)).isEqualTo(5_000_000);
    }

    /** Runs {@code count} tasks released at the same moment; counts results by error code ("ok" for success). */
    private Map<String, Integer> runTogether(int count, java.util.function.IntFunction<Callable<?>> task) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(count);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<String>> futures = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            Callable<?> work = task.apply(i);
            futures.add(pool.submit(() -> {
                start.await();
                try {
                    work.call();
                    return "ok";
                } catch (Errors.InsufficientBalance | Errors.LimitExceeded e) {
                    return ((com.vault.common.ApiException) e).code();
                }
            }));
        }
        start.countDown();
        Map<String, Integer> counts = new ConcurrentHashMap<>();
        for (Future<String> f : futures) {
            counts.merge(f.get(60, TimeUnit.SECONDS), 1, Integer::sum); // any other exception fails the test
        }
        pool.shutdown();
        return counts;
    }
}
