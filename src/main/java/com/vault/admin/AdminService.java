package com.vault.admin;

import com.vault.audit.AuditAction;
import com.vault.audit.AuditEvent;
import com.vault.audit.AuditEventRepository;
import com.vault.audit.AuditLog;
import com.vault.common.Errors;
import com.vault.config.VaultProperties;
import com.vault.demo.DemoAccounts;
import com.vault.history.HistoryService.PageView;
import com.vault.ledger.LedgerEntryRepository;
import com.vault.user.Role;
import com.vault.user.User;
import com.vault.user.UserRepository;
import com.vault.wallet.Wallet;
import com.vault.wallet.WalletRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

/** What an admin can see and do. Every change is written to the audit log. */
@Service
public class AdminService {

    private final UserRepository users;
    private final WalletRepository wallets;
    private final LedgerEntryRepository entries;
    private final AuditEventRepository auditEvents;
    private final AuditLog audit;
    private final boolean demo;

    public AdminService(UserRepository users, WalletRepository wallets, LedgerEntryRepository entries,
                        AuditEventRepository auditEvents, AuditLog audit, VaultProperties properties) {
        this.demo = properties.demo() != null && properties.demo().enabled();
        this.users = users;
        this.wallets = wallets;
        this.entries = entries;
        this.auditEvents = auditEvents;
        this.audit = audit;
    }

    public record UserRow(Long id, String fullName, String email, String phone, Role role,
                          Long balancePaise, Wallet.Status walletStatus, Instant joinedAt) {
    }

    public record AuditRow(Long id, Instant at, String action, Long actorUserId, Long targetUserId, String details) {
    }

    /** One wallet whose stored balance disagrees with the sum of its ledger lines. */
    public record Mismatch(Long walletId, long storedBalancePaise, long ledgerSumPaise) {
    }

    /** {@code healthy} is true when entries sum to zero and every wallet matches its lines. */
    public record LedgerCheck(boolean healthy, long sumOfAllEntriesPaise, int walletsChecked, List<Mismatch> mismatches) {
    }

    @Transactional(readOnly = true)
    public PageView<UserRow> users(String search, int page, int size) {
        Page<User> result = search == null || search.isBlank()
                ? users.findAll(PageRequest.of(page, size, Sort.by("id")))
                : demo
                ? users.searchByName(search.trim().toLowerCase(), PageRequest.of(page, size, Sort.by("id")))
                : users.search(search.trim().toLowerCase(), PageRequest.of(page, size, Sort.by("id")));
        return new PageView<>(result.map(this::row).getContent(), page, size,
                result.getTotalElements(), result.getTotalPages());
    }

    @Transactional
    public UserRow freeze(Long adminId, Long userId, String reason) {
        return setFrozen(adminId, userId, reason, true);
    }

    @Transactional
    public UserRow unfreeze(Long adminId, Long userId, String reason) {
        return setFrozen(adminId, userId, reason, false);
    }

    @Transactional(readOnly = true)
    public PageView<AuditRow> audit(Long userId, int page, int size) {
        Page<AuditEvent> result = auditEvents.recent(userId, PageRequest.of(page, size));
        return new PageView<>(result.map(e -> new AuditRow(e.getId(), e.getAt(), e.getAction().name(),
                e.getActorUserId(), e.getTargetUserId(), e.getDetails())).getContent(),
                page, size, result.getTotalElements(), result.getTotalPages());
    }

    /** Reconciliation: recompute every balance from the ledger and compare. */
    @Transactional(readOnly = true)
    public LedgerCheck checkLedger() {
        long total = entries.sumOfAllEntries();
        List<Wallet> all = wallets.findAll();
        List<Mismatch> mismatches = all.stream()
                .map(w -> new Mismatch(w.getId(), w.getBalancePaise(), entries.sumForWallet(w.getId())))
                .filter(m -> m.storedBalancePaise() != m.ledgerSumPaise())
                .toList();
        return new LedgerCheck(total == 0 && mismatches.isEmpty(), total, all.size(), mismatches);
    }

    private UserRow setFrozen(Long adminId, Long userId, String reason, boolean frozen) {
        if (reason == null || reason.isBlank()) {
            throw new Errors.BadRequest("give a reason; it goes into the audit log");
        }
        Long walletId = wallets.findIdByOwnerId(userId)
                .orElseThrow(() -> new Errors.NotFound("no user wallet with that id"));
        // Lock the wallet like a payment does, so a freeze can't land halfway through one.
        Wallet wallet = wallets.lockAllInIdOrder(List.of(walletId)).get(0);
        if (frozen) {
            wallet.freeze();
        } else {
            wallet.unfreeze();
        }
        audit.record(frozen ? AuditAction.WALLET_FROZEN : AuditAction.WALLET_UNFROZEN, adminId, userId, reason.strip());
        return row(wallet.getOwner());
    }

    private UserRow row(User user) {
        Wallet wallet = wallets.findByOwnerId(user.getId()).orElse(null);
        // On the public demo anyone can be the admin, so visitors' own contact details stay hidden.
        boolean hide = demo && !DemoAccounts.isDemo(user.getEmail());
        return new UserRow(user.getId(), user.getFullName(),
                hide ? maskEmail(user.getEmail()) : user.getEmail(),
                hide ? maskPhone(user.getPhone()) : user.getPhone(), user.getRole(),
                wallet == null ? null : wallet.getBalancePaise(), wallet == null ? null : wallet.getStatus(),
                user.getCreatedAt());
    }

    static String maskEmail(String email) {
        int at = email.indexOf('@');
        return at <= 0 ? "•••" : email.charAt(0) + "•••" + email.substring(at);
    }

    static String maskPhone(String phone) {
        return phone.length() <= 4 ? "••••" : "••••••" + phone.substring(phone.length() - 4);
    }
}
