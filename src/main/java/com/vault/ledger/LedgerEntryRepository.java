package com.vault.ledger;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;

public interface LedgerEntryRepository extends JpaRepository<LedgerEntry, Long> {

    Optional<LedgerEntry> findByTransactionIdAndWalletId(Long transactionId, Long walletId);

    /** Must be 0 at all times: the whole point of double entry. */
    @Query("select coalesce(sum(e.amountPaise), 0) from LedgerEntry e")
    long sumOfAllEntries();

    @Query("select coalesce(sum(e.amountPaise), 0) from LedgerEntry e where e.wallet.id = :walletId")
    long sumForWallet(Long walletId);
}
