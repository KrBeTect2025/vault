package com.vault.ledger;

import com.vault.wallet.Wallet;

/** One line a transaction wants written: this wallet, this signed amount (+ in, - out). */
public record Posting(Wallet wallet, long signedPaise) {

    public Posting {
        if (signedPaise == 0) {
            throw new IllegalArgumentException("a posting cannot be zero");
        }
    }

    public static Posting debit(Wallet wallet, long paise) {
        return new Posting(wallet, -paise);
    }

    public static Posting credit(Wallet wallet, long paise) {
        return new Posting(wallet, paise);
    }
}
