package com.vault.history;

import com.vault.common.Errors;
import com.vault.config.VaultProperties;
import com.vault.ledger.LedgerEntry;
import com.vault.ledger.LedgerEntryRepository;
import com.vault.payment.TransactionView;
import com.vault.user.User;
import com.vault.wallet.Wallet;
import com.vault.wallet.WalletRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.List;
import java.util.Locale;

/** Reads a wallet's past: a filtered, paged history, and month statements. */
@Service
public class HistoryService {

    static final int MAX_PAGE_SIZE = 100;

    private final WalletRepository wallets;
    private final LedgerEntryRepository entries;
    private final VaultProperties properties;
    private final Clock clock;

    public HistoryService(WalletRepository wallets, LedgerEntryRepository entries,
                          VaultProperties properties, Clock clock) {
        this.wallets = wallets;
        this.entries = entries;
        this.properties = properties;
        this.clock = clock;
    }

    public enum Direction {
        ALL(0), IN(1), OUT(-1);

        final int sign;

        Direction(int sign) {
            this.sign = sign;
        }

        static Direction parse(String text) {
            try {
                return text == null ? ALL : valueOf(text.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                throw new Errors.BadRequest("direction must be all, in or out");
            }
        }
    }

    /** A page of results in a stable JSON shape (Spring's Page type is not meant to be serialised). */
    public record PageView<T>(List<T> items, int page, int size, long totalItems, int totalPages) {
    }

    /** {@code from} and {@code to} are inclusive calendar days in IST; either may be null. */
    @Transactional(readOnly = true)
    public PageView<TransactionView> history(Long userId, Direction direction, LocalDate from, LocalDate to,
                                             int page, int size) {
        if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) {
            throw new Errors.BadRequest("page must be 0 or more and size between 1 and " + MAX_PAGE_SIZE);
        }
        if (from != null && to != null && from.isAfter(to)) {
            throw new Errors.BadRequest("'from' must not be after 'to'");
        }
        ZoneId zone = properties.zone();
        Instant start = from == null ? Instant.EPOCH : from.atStartOfDay(zone).toInstant();
        Instant end = to == null ? clock.instant().plusSeconds(1) : to.plusDays(1).atStartOfDay(zone).toInstant();
        Page<LedgerEntry> result = entries.history(walletId(userId), start, end, direction.sign, PageRequest.of(page, size));
        return new PageView<>(result.map(TransactionView::of).getContent(), page, size,
                result.getTotalElements(), result.getTotalPages());
    }

    @Transactional(readOnly = true)
    public Statement statement(Long userId, YearMonth month) {
        if (month.isAfter(YearMonth.now(clock.withZone(properties.zone())))) {
            throw new Errors.BadRequest("that month has not happened yet");
        }
        Wallet wallet = wallets.findByOwnerId(userId).orElseThrow(() -> new Errors.NotFound("no wallet"));
        ZoneId zone = properties.zone();
        Instant start = month.atDay(1).atStartOfDay(zone).toInstant();
        Instant end = month.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant();

        long opening = entries.findFirstByWallet_IdAndCreatedAtBeforeOrderByCreatedAtDescIdDesc(wallet.getId(), start)
                .map(LedgerEntry::getBalanceAfterPaise)
                .orElse(0L);
        List<Statement.Line> lines = entries.linesBetween(wallet.getId(), start, end).stream()
                .map(e -> new Statement.Line(e.getCreatedAt().atZone(zone).toLocalDateTime(),
                        e.getTransaction().describeFor(wallet), e.getTransaction().getNote(),
                        e.getAmountPaise(), e.getBalanceAfterPaise(), e.getTransaction().getPublicId()))
                .toList();
        long closing = lines.isEmpty() ? opening : lines.get(lines.size() - 1).balanceAfterPaise();
        User owner = wallet.getOwner();
        return new Statement(owner.getFullName(), owner.getEmail(), month, opening, closing, lines);
    }

    private Long walletId(Long userId) {
        return wallets.findIdByOwnerId(userId).orElseThrow(() -> new Errors.NotFound("no wallet"));
    }
}
