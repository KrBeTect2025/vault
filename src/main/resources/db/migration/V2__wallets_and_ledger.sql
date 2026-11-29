-- One wallet per user, plus SYSTEM wallets that stand for the outside world.
-- Balances are whole paise (Rs 150.25 = 15025), so there is never any rounding.
CREATE TABLE wallets (
    id            BIGSERIAL PRIMARY KEY,
    user_id       BIGINT UNIQUE REFERENCES users (id),
    kind          VARCHAR(10) NOT NULL CHECK (kind IN ('USER', 'SYSTEM')),
    status        VARCHAR(10) NOT NULL CHECK (status IN ('ACTIVE', 'FROZEN')),
    balance_paise BIGINT      NOT NULL,
    created_at    TIMESTAMPTZ NOT NULL,
    -- the last line of defence: the database itself refuses an overdrawn user wallet
    CONSTRAINT user_wallet_not_negative CHECK (kind = 'SYSTEM' OR balance_paise >= 0),
    CONSTRAINT user_wallet_has_owner CHECK ((kind = 'USER') = (user_id IS NOT NULL))
);

-- Money added by top-ups comes out of this wallet; its balance goes negative by
-- exactly the amount users have added, which keeps every top-up double-entry.
INSERT INTO wallets (kind, status, balance_paise, created_at) VALUES ('SYSTEM', 'ACTIVE', 0, now());

-- Every money movement. One table for all types (TOP_UP, TRANSFER), told apart by "type".
CREATE TABLE transactions (
    id                  BIGSERIAL PRIMARY KEY,
    public_id           UUID        NOT NULL UNIQUE,
    type                VARCHAR(20) NOT NULL,
    amount_paise        BIGINT      NOT NULL CHECK (amount_paise > 0),
    from_wallet_id      BIGINT      NOT NULL REFERENCES wallets (id),
    to_wallet_id        BIGINT      NOT NULL REFERENCES wallets (id),
    note                VARCHAR(140),
    initiated_by        BIGINT      NOT NULL REFERENCES users (id),
    idempotency_key     VARCHAR(64) NOT NULL,
    request_fingerprint VARCHAR(200) NOT NULL,
    created_at          TIMESTAMPTZ NOT NULL,
    CONSTRAINT different_wallets CHECK (from_wallet_id <> to_wallet_id),
    -- the same user can never use the same Idempotency-Key twice
    CONSTRAINT one_use_per_key UNIQUE (initiated_by, idempotency_key)
);

-- Double-entry ledger: every transaction writes entries that add up to zero.
-- amount_paise is positive for money in (credit) and negative for money out (debit).
CREATE TABLE ledger_entries (
    id                  BIGSERIAL PRIMARY KEY,
    transaction_id      BIGINT      NOT NULL REFERENCES transactions (id),
    wallet_id           BIGINT      NOT NULL REFERENCES wallets (id),
    amount_paise        BIGINT      NOT NULL CHECK (amount_paise <> 0),
    balance_after_paise BIGINT      NOT NULL,
    created_at          TIMESTAMPTZ NOT NULL
);

CREATE INDEX ledger_entries_by_wallet ON ledger_entries (wallet_id, created_at DESC, id DESC);
CREATE INDEX transactions_outgoing ON transactions (from_wallet_id, created_at);
