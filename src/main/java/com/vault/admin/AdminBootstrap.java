package com.vault.admin;

import com.vault.config.VaultProperties;
import com.vault.user.Contacts;
import com.vault.user.Role;
import com.vault.user.User;
import com.vault.user.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.time.Clock;

/**
 * Admins cannot sign up through the API. If VAULT_ADMIN_EMAIL and
 * VAULT_ADMIN_PASSWORD are set, this creates that admin once, at startup.
 * Admins have no wallet: they manage the system, they don't use it.
 */
@Component
class AdminBootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrap.class);
    /** Admins log in by email; the phone column is required, so they get this placeholder. */
    static final String ADMIN_PHONE = "0000000000";

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final VaultProperties properties;
    private final Clock clock;

    AdminBootstrap(UserRepository users, PasswordEncoder passwordEncoder, VaultProperties properties, Clock clock) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.properties = properties;
        this.clock = clock;
    }

    @Override
    public void run(ApplicationArguments args) {
        String email = properties.admin().email();
        String password = properties.admin().password();
        if (email == null || email.isBlank() || password == null || password.isBlank()) {
            return;
        }
        if (password.length() < 12) {
            throw new IllegalStateException("VAULT_ADMIN_PASSWORD must be at least 12 characters");
        }
        String normalized = Contacts.normalizeEmail(email);
        if (users.existsByEmail(normalized)) {
            return;
        }
        users.save(new User("Administrator", normalized, ADMIN_PHONE, passwordEncoder.encode(password),
                Role.ADMIN, clock.instant()));
        log.info("created admin account {}", normalized);
    }
}
