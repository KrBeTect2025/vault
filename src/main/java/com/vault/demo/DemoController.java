package com.vault.demo;

import com.vault.config.VaultProperties;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Tells the login page whether this is the public demo, and which accounts to offer. */
@RestController
class DemoController {

    record DemoAccount(String key, String name, String login, String role) {
    }

    record DemoInfo(boolean enabled, String password, List<DemoAccount> accounts) {
    }

    private final VaultProperties properties;

    DemoController(VaultProperties properties) {
        this.properties = properties;
    }

    @GetMapping("/api/demo")
    DemoInfo demo() {
        if (properties.demo() == null || !properties.demo().enabled()) {
            return new DemoInfo(false, null, List.of());
        }
        return new DemoInfo(true, DemoAccounts.PASSWORD, DemoAccounts.ALL.stream()
                .map(a -> new DemoAccount(a.key(), a.fullName(), a.email(), a.role().name()))
                .toList());
    }
}
