package com.vault.payment;

import com.vault.ledger.LedgerEntry;
import com.vault.ledger.Transaction;

import java.time.Instant;
import java.util.UUID;

/**
 * A transaction as one user sees it. {@code amountPaise} is signed from their side:
 * negative when money left their wallet, positive when it arrived.
 */
public record TransactionView(UUID id, String type, long amountPaise, String description,
                              String note, long balanceAfterPaise, Instant createdAt) {

    /** A ledger line already knows whose wallet it is, the signed amount and the balance after. */
    public static TransactionView of(LedgerEntry entry) {
        Transaction tx = entry.getTransaction();
        return new TransactionView(tx.getPublicId(), tx.type(), entry.getAmountPaise(),
                tx.describeFor(entry.getWallet()), tx.getNote(), entry.getBalanceAfterPaise(), tx.getCreatedAt());
    }
}
