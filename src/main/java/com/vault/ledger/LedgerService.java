package com.vault.ledger;

import com.vault.wallet.Wallet;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.List;

/**
 * Writes transactions into the double-entry ledger.
 *
 * <p>Rule 1: the postings of one transaction add up to zero, so money only moves,
 * it is never created or destroyed. Rule 2: each wallet's balance changes in the
 * same database transaction as its ledger line, so the two can never disagree.
 */
@Service
public class LedgerService {

    private final TransactionRepository transactions;
    private final LedgerEntryRepository entries;
    private final Clock clock;

    public LedgerService(TransactionRepository transactions, LedgerEntryRepository entries, Clock clock) {
        this.transactions = transactions;
        this.entries = entries;
        this.clock = clock;
    }

    /** The caller must already hold the locks on every wallet involved. */
    @Transactional(propagation = Propagation.MANDATORY)
    public <T extends Transaction> T record(T transaction) {
        List<Posting> postings = transaction.postings();
        long sum = postings.stream().mapToLong(Posting::signedPaise).sum();
        if (sum != 0) {
            throw new IllegalStateException("postings of " + transaction.type() + " add up to " + sum + ", not 0");
        }
        T saved = transactions.save(transaction);
        for (Posting posting : postings) {
            Wallet wallet = posting.wallet();
            long balanceAfter = posting.signedPaise() > 0
                    ? wallet.credit(posting.signedPaise())
                    : wallet.debit(-posting.signedPaise());
            entries.save(new LedgerEntry(saved, wallet, posting.signedPaise(), balanceAfter, clock.instant()));
        }
        return saved;
    }
}
