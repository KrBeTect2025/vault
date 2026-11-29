package com.vault.ledger;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface LedgerEntryRepository extends JpaRepository<LedgerEntry, Long> {

    Optional<LedgerEntry> findByTransactionIdAndWalletId(Long transactionId, Long walletId);

    /**
     * One page of a wallet's history, newest first. The "join fetch" loads each entry's
     * transaction and both wallets' owners in the same query, instead of one extra query
     * per row (the N+1 problem).
     */
    @Query(value = """
            select e from LedgerEntry e
              join fetch e.transaction t
              join fetch t.from f left join fetch f.owner
              join fetch t.to d left join fetch d.owner
            where e.wallet.id = :walletId and e.createdAt >= :from and e.createdAt < :to
              and (:direction = 0 or (:direction = 1 and e.amountPaise > 0) or (:direction = -1 and e.amountPaise < 0))
            order by e.createdAt desc, e.id desc""",
            countQuery = """
            select count(e) from LedgerEntry e
            where e.wallet.id = :walletId and e.createdAt >= :from and e.createdAt < :to
              and (:direction = 0 or (:direction = 1 and e.amountPaise > 0) or (:direction = -1 and e.amountPaise < 0))""")
    Page<LedgerEntry> history(Long walletId, Instant from, Instant to, int direction, Pageable pageable);

    /** Every line in a period, oldest first, for a statement. */
    @Query("""
            select e from LedgerEntry e
              join fetch e.transaction t
              join fetch t.from f left join fetch f.owner
              join fetch t.to d left join fetch d.owner
            where e.wallet.id = :walletId and e.createdAt >= :from and e.createdAt < :to
            order by e.createdAt, e.id""")
    List<LedgerEntry> linesBetween(Long walletId, Instant from, Instant to);

    /** The last line before a moment: its balance is the opening balance of a statement. */
    Optional<LedgerEntry> findFirstByWallet_IdAndCreatedAtBeforeOrderByCreatedAtDescIdDesc(Long walletId, Instant before);

    /** Must be 0 at all times: the whole point of double entry. */
    @Query("select coalesce(sum(e.amountPaise), 0) from LedgerEntry e")
    long sumOfAllEntries();

    @Query("select coalesce(sum(e.amountPaise), 0) from LedgerEntry e where e.wallet.id = :walletId")
    long sumForWallet(Long walletId);
}
