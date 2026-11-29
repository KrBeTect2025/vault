package com.vault.auth;

import com.vault.user.User;
import org.springframework.stereotype.Component;

/** Placeholder until wallets exist (stage 2). */
@Component
class NoAccountsYet implements AccountOpener {

    @Override
    public void openFor(User user) {
    }
}
