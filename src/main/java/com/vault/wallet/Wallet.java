package com.vault.wallet;

import com.vault.common.Errors;
import com.vault.common.Money;
import com.vault.user.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;

import java.time.Instant;

/**
 * Holds a balance. The balance can only change through {@link #credit} and
 * {@link #debit}, which the ledger calls while the wallet row is locked; there
 * is no setter. A wallet enforces its own rules: a user wallet can't go below
 * zero and a frozen wallet can't send.
 */
@Entity
@Table(name = "wallets")
public class Wallet {

    public enum Kind { USER, SYSTEM }

    public enum Status { ACTIVE, FROZEN }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id")
    private User owner;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Kind kind;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Status status;

    @Column(name = "balance_paise", nullable = false)
    private long balancePaise;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected Wallet() {
    }

    public static Wallet forUser(User owner, Instant now) {
        Wallet wallet = new Wallet();
        wallet.owner = owner;
        wallet.kind = Kind.USER;
        wallet.status = Status.ACTIVE;
        wallet.createdAt = now;
        return wallet;
    }

    /** Money in. Always allowed, even when frozen ("receive only"). */
    public long credit(long paise) {
        requirePositive(paise);
        balancePaise = Math.addExact(balancePaise, paise);
        return balancePaise;
    }

    /** Money out. A user wallet may not go negative; system wallets may (they stand for the outside world). */
    public long debit(long paise) {
        requirePositive(paise);
        if (kind == Kind.USER && balancePaise < paise) {
            throw new Errors.InsufficientBalance("balance is " + Money.format(balancePaise)
                    + ", which is less than " + Money.format(paise));
        }
        balancePaise = Math.subtractExact(balancePaise, paise);
        return balancePaise;
    }

    /** Sending and adding money are both blocked while frozen. */
    public void requireCanSpend() {
        if (status == Status.FROZEN) {
            throw new Errors.AccountFrozen();
        }
    }

    public void freeze() {
        status = Status.FROZEN;
    }

    public void unfreeze() {
        status = Status.ACTIVE;
    }

    private static void requirePositive(long paise) {
        if (paise <= 0) {
            throw new IllegalArgumentException("amount must be positive, got " + paise);
        }
    }

    public Long getId() {
        return id;
    }

    public User getOwner() {
        return owner;
    }

    public Kind getKind() {
        return kind;
    }

    public Status getStatus() {
        return status;
    }

    public long getBalancePaise() {
        return balancePaise;
    }
}
