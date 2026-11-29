package com.vault.payment;

import com.vault.audit.AuditAction;
import com.vault.audit.AuditLog;
import com.vault.common.Errors;
import com.vault.common.Money;
import com.vault.config.VaultProperties;
import com.vault.ledger.LedgerEntryRepository;
import com.vault.ledger.LedgerService;
import com.vault.ledger.TopUp;
import com.vault.ledger.Transaction;
import com.vault.ledger.Transfer;
import com.vault.ledger.TransactionRepository;
import com.vault.user.Contacts;
import com.vault.user.User;
import com.vault.user.UserRepository;
import com.vault.wallet.Wallet;
import com.vault.wallet.WalletRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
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
    private final UserRepository users;
    private final TransactionRepository transactions;
    private final LedgerEntryRepository entries;
    private final LedgerService ledger;
    private final AuditLog audit;
    private final VaultProperties properties;
    private final Clock clock;

    public PaymentService(WalletRepository wallets, UserRepository users, TransactionRepository transactions, LedgerEntryRepository entries,
                          LedgerService ledger, AuditLog audit, VaultProperties properties, Clock clock) {
        this.wallets = wallets;
        this.users = users;
        this.transactions = transactions;
        this.entries = entries;
        this.ledger = ledger;
        this.audit = audit;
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
        audit.record(AuditAction.TOP_UP, userId, userId, Money.format(amountPaise) + " (" + topUp.getPublicId() + ")");
        return new Outcome(viewFor(topUp, mine), false);
    }

    @Transactional
    public Outcome transfer(Long senderId, String recipient, long amountPaise, String note, String idempotencyKey) {
        requireValidKey(idempotencyKey);
        long dailyLimit = properties.limits().dailySendLimitPaise();
        requireAmountBetween(amountPaise, MIN_AMOUNT_PAISE, dailyLimit, "a transfer");
        String cleanNote = note == null || note.isBlank() ? null : note.strip();
        if (cleanNote != null && cleanNote.length() > 140) {
            throw new Errors.BadRequest("the note can be at most 140 characters");
        }

        User receiver = findRecipient(recipient);
        if (receiver.getId().equals(senderId)) {
            throw new Errors.BadRequest("you cannot send money to yourself");
        }
        Long fromId = wallets.findIdByOwnerId(senderId).orElseThrow(() -> new Errors.NotFound("no wallet"));
        Long toId = wallets.findIdByOwnerId(receiver.getId()).orElseThrow(() -> new Errors.NotFound("no wallet"));
        String fingerprint = Transfer.TYPE + ":" + toId + ":" + amountPaise + ":" + cleanNote;

        Optional<Outcome> earlier = replay(senderId, fromId, idempotencyKey, fingerprint);
        if (earlier.isPresent()) {
            return earlier.get();
        }
        Map<Long, Wallet> locked = lock(fromId, toId);
        earlier = replay(senderId, fromId, idempotencyKey, fingerprint);
        if (earlier.isPresent()) {
            return earlier.get();
        }

        Wallet from = locked.get(fromId);
        from.requireCanSpend(); // a frozen receiver is fine: frozen means "receive only"
        long sentToday = transactions.totalSentSince(fromId, startOfToday());
        if (sentToday + amountPaise > dailyLimit) {
            throw new Errors.LimitExceeded("daily limit is " + Money.format(dailyLimit) + "; you have "
                    + Money.format(dailyLimit - sentToday) + " left today");
        }
        Transfer transfer = ledger.record(new Transfer(amountPaise, from, locked.get(toId), cleanNote, senderId,
                idempotencyKey, fingerprint, clock.instant()));
        audit.record(AuditAction.TRANSFER, senderId, receiver.getId(),
                Money.format(amountPaise) + " (" + transfer.getPublicId() + ")");
        return new Outcome(viewFor(transfer, from), false);
    }

    private User findRecipient(String recipient) {
        if (recipient == null || recipient.isBlank()) {
            throw new Errors.BadRequest("say who to send to: an email or a phone number");
        }
        Optional<User> found = Contacts.looksLikeEmail(recipient)
                ? users.findByEmail(Contacts.normalizeEmail(recipient))
                : Contacts.normalizePhone(recipient).flatMap(users::findByPhone);
        return found.orElseThrow(() -> new Errors.NotFound("no Vault user with that email or phone"));
    }

    /** Midnight today in India, as an instant: the daily limit resets then. */
    private Instant startOfToday() {
        return LocalDate.now(clock.withZone(properties.zone())).atStartOfDay(properties.zone()).toInstant();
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
        return entries.findByTransactionIdAndWalletId(tx.getId(), viewer.getId())
                .map(TransactionView::of)
                .orElseThrow(() -> new IllegalStateException("transaction " + tx.getId() + " has no line for wallet " + viewer.getId()));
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
