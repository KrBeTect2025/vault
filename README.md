# Vault

A digital wallet backend in Java 21 and Spring Boot 4, with PostgreSQL and a small web front end. People sign up, add money, send it to each other by email or phone number, and download monthly statements. Admins can freeze accounts, read an audit log and reconcile the ledger.

The focus is on what makes money software hard: payments that arrive at the same moment, retries that must not pay twice, and balances that can be proven correct.

![Wallet](docs/screenshots/wallet.png)

| Admin | Phone |
|---|---|
| ![Admin](docs/screenshots/admin.png) | ![Phone](docs/screenshots/mobile.png) |

## Try the demo

With `VAULT_DEMO=true` the app becomes a public demo: the login page offers one-click accounts (three people with a little history, and an admin), and a "Things to try" card sends the same payment twice at the same moment to show it is charged once. The demo resets every hour (frozen demo wallets unfrozen, empty ones refilled), and since anyone can be the admin, visitors' own emails and phone numbers are masked in the admin view and can't be searched.

![Login](docs/screenshots/login.png)

## Features

- **Accounts**: sign up with name, email, Indian mobile number and password; log in with email or phone.
- **Wallet**: add money (instant demo top-up, up to ₹1,00,000 at a time) and send money to another user, with an optional note.
- **Rules**: no overdraft, a ₹50,000 daily sending limit (midnight to midnight IST), and frozen accounts can receive but not send.
- **History**: filter by money in or out and by date, with pagination; monthly statements as CSV or PDF.
- **Admin**: search users with balances, freeze or unfreeze with a reason, read the audit log, run a ledger check.

## The hard parts

### 1. Two payments at the same moment

If Alice has ₹2,500 and 100 payments of ₹100 arrive together, a naive "read balance, check, write balance" lets many of them read the same ₹2,500 and all succeed. Money appears from nowhere.

Every payment locks the wallet rows it touches (`SELECT ... FOR UPDATE`) and checks the balance on the locked, current row. Wallets are always locked in id order, so A→B and B→A at the same time cannot deadlock.

`ConcurrencyTest` fires real parallel threads at PostgreSQL:

| Scenario | With the lock | Lock removed |
|---|---|---|
| 100 payments of ₹100 from ₹2,500 | exactly 25 succeed, balance ₹0 | all 100 "succeed" |
| ₹50,000 daily limit, 20 payments of ₹5,000 | exactly 10 succeed | 14 succeed |
| 60 payments both ways between two wallets | all finish, no deadlock | |

### 2. Retries must not pay twice

Every money-moving request carries an `Idempotency-Key` header (the page makes a UUID per payment). The key is stored with the transaction under a unique constraint. A retry with the same key returns the original result with `Idempotent-Replayed: true`; the same key with a different amount or recipient is a `409`. The key is checked again after the locks are taken, so 20 identical requests sent at once pay exactly once and all get the same transaction back.

### 3. Balances you can prove

Every movement is written to a **double-entry ledger**: each transaction writes lines that add up to zero (−₹500 from the sender, +₹500 to the receiver). Top-ups come out of a system funding wallet, so they are double-entry too. A wallet's balance is updated in the same database transaction as its ledger line, a `CHECK` constraint makes the database itself refuse a negative user balance, and the admin **ledger check** recomputes every balance from the ledger and compares.

### 4. Login that is hard to steal

- Short-lived access tokens (15 minutes, signed JWT) held in page memory only, never in `localStorage`.
- A 7-day refresh token in an `HttpOnly`, `Secure`, `SameSite=Strict` cookie scoped to `/api/auth`, stored on the server only as a SHA-256 hash.
- **Rotation with reuse detection**: each refresh replaces the token; if an already-rotated token is presented again, it was copied, so every session from that login is revoked and the event is audited.
- Login runs one BCrypt check even for unknown emails, so response time doesn't reveal which emails are registered.
- A strict Content Security Policy (no inline scripts), and user text is always inserted as text, never HTML. CSV statements prefix cells starting with `= + - @` so a malicious note can't run as a spreadsheet formula.

## Architecture

```mermaid
flowchart LR
    UI[Web page<br/>HTML + JS] -->|JSON + Bearer token| API
    subgraph Spring Boot
        API[Controllers] --> S[Services<br/>Auth, Payment, History, Admin]
        S --> L[LedgerService<br/>double entry]
        S --> A[AuditLog]
        L --> R[(Repositories)]
        S --> R
    end
    R --> DB[(PostgreSQL<br/>Flyway migrations)]
```

```mermaid
erDiagram
    users ||--o| wallets : owns
    wallets ||--o{ ledger_entries : "balance = sum of"
    transactions ||--|{ ledger_entries : "writes (sum = 0)"
    users ||--o{ transactions : initiates
    users ||--o{ refresh_tokens : has
    users ||--o{ audit_events : "actor / target"
```

**Object-oriented design.** `Transaction` is an abstract JPA entity with `TopUp` and `Transfer` subclasses (single-table inheritance). The ledger asks any transaction for its `postings()` and never needs to know the subtype; each subtype describes itself from the viewer's side (`describeFor`: "Sent to Bob" or "Received from Alice"). `Wallet` guards its own invariants (`debit` refuses an overdraft, `requireCanSpend` refuses a frozen wallet) and has no setters. Statement formats are strategies behind a `StatementWriter` interface, so adding a format is a new class only. API errors are one small hierarchy (`ApiException`) turned into RFC 9457 problem details in one place.

## API

| Method | Path | What |
|---|---|---|
| POST | `/api/auth/signup` | create an account, returns an access token and sets the refresh cookie |
| POST | `/api/auth/login` | `{login, password}`, login is an email or a phone number |
| POST | `/api/auth/refresh` | new access token from the refresh cookie (rotates it) |
| POST | `/api/auth/logout` | revoke the session |
| GET | `/api/me` | the logged-in user |
| GET | `/api/wallet` | balance and status |
| POST | `/api/wallet/top-ups` | `{amountPaise}`, needs `Idempotency-Key` |
| POST | `/api/transfers` | `{to, amountPaise, note}`, needs `Idempotency-Key` |
| GET | `/api/wallet/transactions` | `?direction=in\|out&from=&to=&page=&size=` |
| GET | `/api/wallet/statement` | `?month=2026-11&format=csv\|pdf` |
| GET | `/api/admin/users` | `?search=`, admins only |
| POST | `/api/admin/users/{id}/freeze` | `{reason}`, also `/unfreeze` |
| GET | `/api/admin/audit` | `?userId=` |
| GET | `/api/admin/ledger-check` | reconciliation result |

Amounts are always whole paise (`15025` is ₹150.25), so there is no floating-point rounding anywhere. Errors look like `{"status":422,"detail":"...","code":"insufficient_balance"}`.

## Run it

Needs Java 21 and Docker.

```bash
VAULT_ADMIN_EMAIL=admin@vault.local VAULT_ADMIN_PASSWORD=change-me-please ./mvnw spring-boot:run
```

Then open http://localhost:8080. PostgreSQL starts automatically from `compose.yaml`.

```bash
./mvnw test   # 58 tests, against a real PostgreSQL started by Testcontainers
```

## Configuration

| Variable | Purpose |
|---|---|
| `SPRING_DATASOURCE_URL`, `_USERNAME`, `_PASSWORD` | database (not needed locally) |
| `VAULT_JWT_SECRET` | base64, at least 32 bytes; if unset a random key is used and logins end on restart |
| `VAULT_ADMIN_EMAIL`, `VAULT_ADMIN_PASSWORD` | creates the admin account at startup |
| `VAULT_DEMO` | `true` turns on the public demo (seeded accounts with a published password) |
| `PORT`, `DB_POOL_SIZE` | for hosting platforms |

Deploying: `render.yaml` describes a Docker web service on Render with a Neon PostgreSQL database; the `Dockerfile` builds a small image that runs as a non-root user.

## Project layout

```
src/main/java/com/vault/
  auth/      sign-up, login, JWT and refresh-token rotation
  wallet/    the Wallet entity and its rules
  ledger/    Transaction (TopUp, Transfer), ledger entries, LedgerService
  payment/   top-ups and transfers: idempotency, locking, limits
  history/   activity and CSV/PDF statements
  admin/     admin API, admin bootstrap, ledger check
  demo/      public demo: seeded accounts and the hourly reset
  audit/     audit log
  common/    errors, money formatting
  config/    security, JWT, settings
src/main/resources/
  db/migration/   Flyway SQL migrations
  static/         the web page
```
