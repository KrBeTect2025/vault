package com.vault.demo;

import com.vault.user.Role;

import java.util.List;

/**
 * The public demo's accounts. They exist only when VAULT_DEMO=true, and their
 * shared password is shown on the login page, so they hold demo money only.
 */
public final class DemoAccounts {

    /** Public on purpose: anyone visiting the demo may log in with it. */
    public static final String PASSWORD = "vault-demo-2026";
    static final String DOMAIN = "@vault.demo";

    public record Account(String key, String fullName, String email, String phone, Role role) {
    }

    public static final List<Account> ALL = List.of(
            new Account("priya", "Priya Nair", "priya" + DOMAIN, "9800000001", Role.USER),
            new Account("rahul", "Rahul Verma", "rahul" + DOMAIN, "9800000002", Role.USER),
            new Account("ananya", "Ananya Iyer", "ananya" + DOMAIN, "9800000003", Role.USER),
            // not a valid mobile number, so no one can sign up with it
            new Account("admin", "Demo Admin", "admin" + DOMAIN, "0000000001", Role.ADMIN));

    private DemoAccounts() {
    }

    public static boolean isDemo(String email) {
        return email != null && email.endsWith(DOMAIN);
    }
}
