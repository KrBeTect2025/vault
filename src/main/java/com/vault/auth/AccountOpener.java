package com.vault.auth;

import com.vault.user.User;

/**
 * Whatever must exist for a brand-new user (their wallet, from stage 2). An
 * interface keeps the auth code from depending on the wallet code directly.
 */
@FunctionalInterface
public interface AccountOpener {

    void openFor(User user);
}
