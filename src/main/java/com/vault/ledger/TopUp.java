package com.vault.ledger;

import com.vault.wallet.Wallet;
import jakarta.persistence.DiscriminatorValue;
import jakarta.persistence.Entity;

import java.time.Instant;

/** Money added from outside: from the system funding wallet into a user's wallet. */
@Entity
@DiscriminatorValue(TopUp.TYPE)
public class TopUp extends Transaction {

    public static final String TYPE = "TOP_UP";

    protected TopUp() {
    }

    public TopUp(long amountPaise, Wallet funding, Wallet userWallet, Long userId,
                 String idempotencyKey, String fingerprint, Instant createdAt) {
        super(amountPaise, funding, userWallet, null, userId, idempotencyKey, fingerprint, createdAt);
        if (funding.getKind() != Wallet.Kind.SYSTEM || userWallet.getKind() != Wallet.Kind.USER) {
            throw new IllegalArgumentException("a top-up goes from the funding wallet to a user wallet");
        }
    }

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    public String describeFor(Wallet viewer) {
        return "Added money";
    }
}
