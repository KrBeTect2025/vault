package com.vault.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.time.ZoneId;

/** Every tunable number in one typed place, bound from the {@code vault.*} keys in application.yml. */
@ConfigurationProperties(prefix = "vault")
public record VaultProperties(ZoneId zone, Jwt jwt, Refresh refresh, Limits limits, Admin admin, Demo demo) {

    public record Jwt(String secret, Duration accessTokenTtl) {
    }

    public record Refresh(Duration ttl, boolean cookieSecure) {
    }

    public record Limits(long topUpMaxPaise, long dailySendLimitPaise) {
    }

    public record Admin(String email, String password) {
    }

    /** The public demo: seeded accounts with a shared, published password. */
    public record Demo(boolean enabled) {
    }
}
