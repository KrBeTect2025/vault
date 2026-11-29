package com.vault.wallet;

import com.vault.auth.AccountOpener;
import com.vault.common.Errors;
import com.vault.user.User;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;

@Service
public class WalletService implements AccountOpener {

    private final WalletRepository wallets;
    private final Clock clock;

    public WalletService(WalletRepository wallets, Clock clock) {
        this.wallets = wallets;
        this.clock = clock;
    }

    /** Every new user gets an empty wallet (called by sign-up, through AccountOpener). */
    @Override
    public void openFor(User user) {
        wallets.save(Wallet.forUser(user, clock.instant()));
    }

    @Transactional(readOnly = true)
    public Wallet walletOf(Long userId) {
        return wallets.findByOwnerId(userId).orElseThrow(() -> new Errors.NotFound("no wallet for this user"));
    }
}
