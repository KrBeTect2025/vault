package com.vault.ledger;

import com.vault.wallet.Wallet;
import jakarta.persistence.DiscriminatorValue;
import jakarta.persistence.Entity;

import java.time.Instant;

/** Money sent from one user to another. */
@Entity
@DiscriminatorValue(Transfer.TYPE)
public class Transfer extends Transaction {

    public static final String TYPE = "TRANSFER";

    protected Transfer() {
    }

    public Transfer(long amountPaise, Wallet from, Wallet to, String note, Long senderId,
                    String idempotencyKey, String fingerprint, Instant createdAt) {
        super(amountPaise, from, to, note, senderId, idempotencyKey, fingerprint, createdAt);
        if (from.getKind() != Wallet.Kind.USER || to.getKind() != Wallet.Kind.USER) {
            throw new IllegalArgumentException("transfers are between user wallets");
        }
    }

    @Override
    public String type() {
        return TYPE;
    }

    @Override
    public String describeFor(Wallet viewer) {
        return getFrom().getId().equals(viewer.getId())
                ? "Sent to " + getTo().getOwner().getFullName()
                : "Received from " + getFrom().getOwner().getFullName();
    }
}
