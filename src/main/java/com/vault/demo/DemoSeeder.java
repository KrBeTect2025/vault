package com.vault.demo;

import com.vault.admin.AdminService;
import com.vault.auth.AccountOpener;
import com.vault.payment.PaymentService;
import com.vault.user.Role;
import com.vault.user.User;
import com.vault.user.UserRepository;
import com.vault.wallet.Wallet;
import com.vault.wallet.WalletRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

/**
 * Fills the public demo with people and a little history, so a visitor can log
 * in and see a lived-in wallet. Every seed payment goes through PaymentService
 * like a real one (ledger, limits, audit), with fixed idempotency keys.
 *
 * <p>Anyone can log in as the demo admin, so once an hour the demo is put back
 * into a usable state: frozen demo wallets are unfrozen and empty ones refilled.
 */
@Component
@EnableScheduling
@ConditionalOnProperty(name = "vault.demo.enabled", havingValue = "true")
class DemoSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DemoSeeder.class);
    private static final long REFILL_BELOW_PAISE = 1_000_00;
    private static final long REFILL_PAISE = 20_000_00;

    private final UserRepository users;
    private final WalletRepository wallets;
    private final AccountOpener accountOpener;
    private final PaymentService payments;
    private final AdminService admin;
    private final PasswordEncoder passwordEncoder;
    private final Clock clock;

    DemoSeeder(UserRepository users, WalletRepository wallets, AccountOpener accountOpener, PaymentService payments,
               AdminService admin, PasswordEncoder passwordEncoder, Clock clock) {
        this.users = users;
        this.wallets = wallets;
        this.accountOpener = accountOpener;
        this.payments = payments;
        this.admin = admin;
        this.passwordEncoder = passwordEncoder;
        this.clock = clock;
    }

    @Override
    public void run(ApplicationArguments args) {
        boolean created = false;
        Map<String, Long> ids = new HashMap<>();
        for (DemoAccounts.Account account : DemoAccounts.ALL) {
            User user = users.findByEmail(account.email()).orElse(null);
            if (user == null) {
                user = users.save(new User(account.fullName(), account.email(), account.phone(),
                        passwordEncoder.encode(DemoAccounts.PASSWORD), account.role(), clock.instant()));
                if (account.role() == Role.USER) {
                    accountOpener.openFor(user);
                }
                created = true;
            }
            ids.put(account.key(), user.getId());
        }
        if (created) {
            seedHistory(ids);
            log.info("demo accounts created");
        }
    }

    private void seedHistory(Map<String, Long> id) {
        try {
            payments.topUp(id.get("priya"), 50_000_00, "demo-seed-01");
            payments.topUp(id.get("rahul"), 20_000_00, "demo-seed-02");
            payments.topUp(id.get("ananya"), 15_000_00, "demo-seed-03");
            payments.transfer(id.get("priya"), "rahul@vault.demo", 1_250_50, "Dinner at Saravana Bhavan", "demo-seed-04");
            payments.transfer(id.get("rahul"), "priya@vault.demo", 600_00, "Movie tickets", "demo-seed-05");
            payments.transfer(id.get("priya"), "ananya@vault.demo", 3_499_00, "Goa trip share", "demo-seed-06");
            payments.transfer(id.get("ananya"), "priya@vault.demo", 250_00, "Chai and snacks", "demo-seed-07");
            payments.transfer(id.get("priya"), "rahul@vault.demo", 899_00, "Cab to the airport", "demo-seed-08");
            payments.transfer(id.get("ananya"), "rahul@vault.demo", 1_800_00, "Concert tickets", "demo-seed-09");
        } catch (RuntimeException e) {
            log.warn("demo history only partly seeded: {}", e.getMessage());
        }
    }

    /** Puts the demo back into a usable state; runs hourly. */
    @Scheduled(fixedDelay = 1, initialDelay = 1, timeUnit = java.util.concurrent.TimeUnit.HOURS)
    void reset() {
        String hour = Long.toString(clock.instant().getEpochSecond() / Duration.ofHours(1).toSeconds());
        for (DemoAccounts.Account account : DemoAccounts.ALL) {
            if (account.role() != Role.USER) {
                continue;
            }
            users.findByEmail(account.email()).ifPresent(user -> {
                try {
                    Wallet wallet = wallets.findByOwnerId(user.getId()).orElseThrow();
                    if (wallet.getStatus() == Wallet.Status.FROZEN) {
                        admin.unfreeze(null, user.getId(), "hourly demo reset");
                    }
                    if (wallet.getBalancePaise() < REFILL_BELOW_PAISE) {
                        payments.topUp(user.getId(), REFILL_PAISE, "demo-refill-" + hour);
                    }
                } catch (RuntimeException e) {
                    log.warn("demo reset skipped {}: {}", account.key(), e.getMessage());
                }
            });
        }
    }
}
