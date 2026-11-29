package com.vault.payment;

import com.vault.common.Errors;
import com.vault.common.Money;
import com.vault.config.VaultProperties;
import com.vault.ledger.LedgerEntryRepository;
import com.vault.ledger.LedgerService;
import com.vault.ledger.TopUp;
import com.vault.ledger.Transaction;
import com.vault.ledger.TransactionRepository;
import com.vault.wallet.Wallet;
import com.vault.wallet.WalletRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Every operation that moves money. Each one follows the same five steps:
 *
 * <ol>
 *   <li>If this Idempotency-Key was used before, return that result instead (a retry).</li>
 *   <li>Lock every wallet involved, in id order (SELECT ... FOR UPDATE).</li>
 *   <li>Check the key again: a twin request may have finished while we waited for the lock.</li>
 *   <li>Check the rules (frozen, limits, balance) on the locked, up-to-date rows.</li>
 *   <li>Write it to the ledger. All of this is one database transaction: all or nothing.</li>
 * </ol>
 */
@Service
public class PaymentService {

    private static final Pattern IDEMPOTENCY_KEY = Pattern.compile("[A-Za-z0-9_-]{8,64}");
    static final long MIN_AMOUNT_PAISE = 100; // Rs 1

    private final WalletRepository wallets;
    private final TransactionRepository transactions;
    private final LedgerEntryRepository entries;
    private final LedgerService ledger;
    private final VaultProperties properties;
    private final Clock clock;

    public PaymentService(WalletRepository wallets, TransactionRepository transactions, LedgerEntryRepository entries,
                          LedgerService ledger, VaultProperties properties, Clock clock) {
        this.wallets = wallets;
        this.transactions = transactions;
        this.entries = entries;
        this.ledger = ledger;
        this.properties = properties;
        this.clock = clock;
    }

    /** The result plus whether it was a replay of an earlier request with the same key. */
    public record Outcome(TransactionView transaction, boolean replayed) {
    }

    @Transactional
    public Outcome topUp(Long userId, long amountPaise, String idempotencyKey) {
        requireValidKey(idempotencyKey);
        requireAmountBetween(amountPaise, MIN_AMOUNT_PAISE, properties.limits().topUpMaxPaise(), "a top-up");
        String fingerprint = TopUp.TYPE + ":" + amountPaise;
        Long walletId = wallets.findIdByOwnerId(userId).orElseThrow(() -> new Errors.NotFound("no wallet"));

        Optional<Outcome> earlier = replay(userId, walletId, idempotencyKey, fingerprint);
        if (earlier.isPresent()) {
            return earlier.get();
        }
        Long fundingId = wallets.findSystemWalletId();
        Map<Long, Wallet> locked = lock(walletId, fundingId);
        earlier = replay(userId, walletId, idempotencyKey, fingerprint);
        if (earlier.isPresent()) {
            return earlier.get();
        }

        Wallet mine = locked.get(walletId);
        mine.requireCanSpend();
        TopUp topUp = ledger.record(new TopUp(amountPaise, locked.get(fundingId), mine, userId,
                idempotencyKey, fingerprint, clock.instant()));
        return new Outcome(viewFor(topUp, mine), false);
    }

    // ---- shared steps -------------------------------------------------------------------

    /** Steps 1 and 3: an earlier request with this key, if any. Same key, different request = error. */
    Optional<Outcome> replay(Long userId, Long viewerWalletId, String key, String fingerprint) {
        return transactions.findByInitiatedByAndIdempotencyKey(userId, key).map(earlier -> {
            if (!earlier.getRequestFingerprint().equals(fingerprint)) {
                throw new Errors.IdempotencyKeyReused();
            }
            Wallet viewer = earlier.getFrom().getId().equals(viewerWalletId) ? earlier.getFrom() : earlier.getTo();
            return new Outcome(viewFor(earlier, viewer), true);
        });
    }

    /** Step 2: lock in id order (the repository sorts), return them by id. */
    Map<Long, Wallet> lock(Long... walletIds) {
        List<Wallet> rows = wallets.lockAllInIdOrder(List.of(walletIds));
        return rows.stream().collect(Collectors.toMap(Wallet::getId, Function.identity()));
    }

    TransactionView viewFor(Transaction tx, Wallet viewer) {
        long signed = tx.getFrom().getId().equals(viewer.getId()) ? -tx.getAmountPaise() : tx.getAmountPaise();
        long balanceAfter = entries.findByTransactionIdAndWalletId(tx.getId(), viewer.getId())
                .map(e -> e.getBalanceAfterPaise())
                .orElse(viewer.getBalancePaise());
        return new TransactionView(tx.getPublicId(), tx.type(), signed, tx.describeFor(viewer),
                tx.getNote(), balanceAfter, tx.getCreatedAt());
    }

    static void requireValidKey(String key) {
        if (key == null || !IDEMPOTENCY_KEY.matcher(key).matches()) {
            throw new Errors.BadRequest("send an Idempotency-Key header: 8 to 64 letters, digits, - or _ (a UUID is ideal)");
        }
    }

    static void requireAmountBetween(long paise, long min, long max, String what) {
        if (paise < min || paise > max) {
            throw new Errors.BadRequest(what + " must be between " + Money.format(min) + " and " + Money.format(max));
        }
    }
}
