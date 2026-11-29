package com.vault.ledger;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface TransactionRepository extends JpaRepository<Transaction, Long> {

    Optional<Transaction> findByInitiatedByAndIdempotencyKey(Long initiatedBy, String idempotencyKey);

    Optional<Transaction> findByPublicId(UUID publicId);
}
