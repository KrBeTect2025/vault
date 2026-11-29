package com.vault.ledger;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface TransactionRepository extends JpaRepository<Transaction, Long> {

    Optional<Transaction> findByInitiatedByAndIdempotencyKey(Long initiatedBy, String idempotencyKey);

    Optional<Transaction> findByPublicId(UUID publicId);

    /** Total sent from a wallet since a moment: used for the daily limit. */
    @Query("select coalesce(sum(t.amountPaise), 0) from Transfer t where t.from.id = :walletId and t.createdAt >= :since")
    long totalSentSince(Long walletId, Instant since);
}
