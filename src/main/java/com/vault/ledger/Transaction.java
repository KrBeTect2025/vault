package com.vault.ledger;

import com.vault.wallet.Wallet;
import jakarta.persistence.Column;
import jakarta.persistence.DiscriminatorColumn;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Inheritance;
import jakarta.persistence.InheritanceType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * One money movement, from one wallet to another. Abstract: each kind of
 * movement is a subclass (TopUp, Transfer), stored in the same table and told
 * apart by the "type" column (JPA single-table inheritance).
 *
 * <p>The ledger asks every transaction for its {@link #postings()}. The base class
 * gives the plain "debit the source, credit the destination" pair; a subtype that
 * moves money differently (say, with a fee) overrides it. The ledger never needs to
 * know which subtype it has.
 */
@Entity
@Table(name = "transactions")
@Inheritance(strategy = InheritanceType.SINGLE_TABLE)
@DiscriminatorColumn(name = "type")
public abstract class Transaction {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "public_id", nullable = false, unique = true)
    private UUID publicId;

    @Column(name = "amount_paise", nullable = false)
    private long amountPaise;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "from_wallet_id")
    private Wallet from;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "to_wallet_id")
    private Wallet to;

    @Column(length = 140)
    private String note;

    @Column(name = "initiated_by", nullable = false)
    private Long initiatedBy;

    @Column(name = "idempotency_key", nullable = false)
    private String idempotencyKey;

    @Column(name = "request_fingerprint", nullable = false)
    private String requestFingerprint;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected Transaction() {
    }

    protected Transaction(long amountPaise, Wallet from, Wallet to, String note,
                          Long initiatedBy, String idempotencyKey, String requestFingerprint, Instant createdAt) {
        if (amountPaise <= 0) {
            throw new IllegalArgumentException("amount must be positive");
        }
        if (Objects.equals(from.getId(), to.getId())) {
            throw new IllegalArgumentException("a transaction needs two different wallets");
        }
        this.publicId = UUID.randomUUID();
        this.amountPaise = amountPaise;
        this.from = from;
        this.to = to;
        this.note = note;
        this.initiatedBy = initiatedBy;
        this.idempotencyKey = idempotencyKey;
        this.requestFingerprint = requestFingerprint;
        this.createdAt = createdAt;
    }

    /** The ledger lines this transaction writes. They must add up to zero. */
    public List<Posting> postings() {
        return List.of(Posting.debit(from, amountPaise), Posting.credit(to, amountPaise));
    }

    /** "TOP_UP", "TRANSFER": matches the type column. */
    public abstract String type();

    /** How this transaction reads in the history of {@code viewer}, e.g. "Sent to Bob". */
    public abstract String describeFor(Wallet viewer);

    public Long getId() {
        return id;
    }

    public UUID getPublicId() {
        return publicId;
    }

    public long getAmountPaise() {
        return amountPaise;
    }

    public Wallet getFrom() {
        return from;
    }

    public Wallet getTo() {
        return to;
    }

    public String getNote() {
        return note;
    }

    public Long getInitiatedBy() {
        return initiatedBy;
    }

    public String getRequestFingerprint() {
        return requestFingerprint;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
