package com.vault.payment;

import java.time.Instant;
import java.util.UUID;

/**
 * A transaction as one user sees it. {@code amountPaise} is signed from their side:
 * negative when money left their wallet, positive when it arrived.
 */
public record TransactionView(UUID id, String type, long amountPaise, String description,
                              String note, long balanceAfterPaise, Instant createdAt) {
}
