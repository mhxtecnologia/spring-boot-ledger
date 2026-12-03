# spring-boot-ledger

[![CI](https://github.com/mhxtecnologia/spring-boot-ledger/actions/workflows/ci.yml/badge.svg)](https://github.com/mhxtecnologia/spring-boot-ledger/actions/workflows/ci.yml)

A **double-entry ledger** service in Java 25 and Spring Boot 4. Money moves only through
journal entries whose debits and credits balance, every write is **idempotent**, concurrent
writers are serialized with **optimistic locking and retries**, and the history is
**append-only** — enforced by the application *and* by PostgreSQL itself. Access is granted
per operation through **OAuth 2.0 scopes** in tokens issued by Keycloak.

## Architecture

```mermaid
flowchart LR
    client([Client service]) -->|client credentials| kc[Keycloak<br/>realm ledger]
    client -->|Bearer JWT + Idempotency-Key| web
    subgraph api [Spring Boot API]
        web[web<br/>controllers · RFC 9457 errors] --> app[application<br/>use cases · idempotency · retry]
        app --> domain[domain<br/>accounts · journal entries<br/>pure Java]
        app --> ports{{ports}}
        infra[infrastructure<br/>JdbcClient · security · wiring] -. implements .-> ports
    end
    web -. validates RS256 via JWKS .-> kc
    infra --> pg[(PostgreSQL 18<br/>constraint triggers<br/>append-only)]
```

| Path | What lives there |
|---|---|
| `domain` | Accounts, journal entries and postings. Plain Java records: no Spring, no JDBC |
| `application` | Use cases (`LedgerService`, `AccountService`) and the ports they need |
| `infrastructure.persistence` | Hand-written SQL with `JdbcClient`, optimistic locking in the `UPDATE` |
| `infrastructure.config` | Bean wiring, typed configuration and the resource-server security |
| `web` | REST controllers, DTOs and the problem-details error mapping |
| `db/migration` | Flyway migrations, including the database-level guards |
| `keycloak/` | Realm imported on start: three clients with different scopes |

ArchUnit fails the build if a dependency crosses these boundaries in the wrong direction.

## Technical decisions

- **Double entry, integers only.** A journal entry has 2 to 100 postings, and the debits must
  equal the credits **per currency**. Amounts are `long` minor units (cents); additions use
  `Math.addExact`, so an overflow is rejected instead of wrapping around. Each account keeps
  its balance from the point of view of its normal side (assets and expenses grow on debit,
  liabilities, equity and revenue on credit), so a positive balance always means "has value".
- **Optimistic locking, with retries and no deadlocks.** Balances are read without locks,
  the entry is validated against them, and each account is written with
  `UPDATE … WHERE version = :previous`. If another transaction got there first, the whole
  transaction is rolled back and retried with exponential backoff and full jitter. Accounts
  are always updated in id order, so two entries touching the same accounts never wait on
  each other in a cycle. Exhausted retries answer `409` with `Retry-After`.
- **Idempotency built into the write path.** `POST` requests require an `Idempotency-Key`,
  scoped to the caller (`sub` of the token). The key is claimed **first**, inside the same
  transaction as the entry, against a primary key: a concurrent duplicate blocks on the index
  until the first one finishes and then gets the stored result. A replay answers with the
  original entry and `Idempotent-Replayed: true`; the same key with a different body answers
  `422`. Only successful writes are remembered, so a rejected request can be fixed and resent.
- **The database defends itself.** Even raw SQL cannot break the ledger: a deferred
  constraint trigger rejects any commit whose postings do not balance, triggers make
  `journal_entries` and `postings` append-only, a `CHECK` forbids negative balances where they
  are not allowed, and a unique index allows a single reversal per entry. Mistakes are fixed
  with a **reversal** entry, never with an `UPDATE`.
- **Auditable statements.** Every posting stores the balance it left on the account, so a
  statement proves itself line by line. Listings use **keyset pagination** (`after` cursor)
  instead of `OFFSET`, so page 1 and page 1000 cost the same.
- **Least-privilege OAuth 2.0.** The API is a stateless resource server. Tokens must be RS256,
  signed by a key from Keycloak's JWKS, with the exact `iss`, the `ledger-api` audience and a
  valid `exp`. Each route needs a scope (`ledger:read`, `ledger:write`, `ledger:admin`) and
  anything not listed is denied. Keycloak's issuer is pinned with `KC_HOSTNAME`, so the token a
  client gets from `localhost` validates inside the Docker network too.
- **Clean errors.** Every error is `application/problem+json` (RFC 9457) with a stable `code`
  (`unbalanced_entry`, `insufficient_funds`, `idempotency_key_reused`…), never a stack trace.
- **Modern runtime.** Java 25 with virtual threads for request handling, UUIDv7 primary keys
  (time-ordered, index-friendly), and a multi-stage build that ships only a JRE on Alpine,
  running as a non-root user with a read-only filesystem and no Linux capabilities.

## Run it

Requires Docker.

```bash
docker compose up --build --wait
```

This starts PostgreSQL, Keycloak (with the `ledger` realm) and the API on
`http://localhost:8080`. Swagger UI is at `http://localhost:8080/swagger-ui.html`.

```bash
# token for the back-office client (scopes: read, write, admin)
TOKEN=$(curl -s -X POST http://localhost:8081/realms/ledger/protocol/openid-connect/token \
  -d grant_type=client_credentials -d client_id=ledger-admin \
  -d client_secret=ledger-admin-dev-secret | jq -r .access_token)

# open two accounts
curl -s -X POST localhost:8080/api/v1/accounts -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' \
  -d '{"code":"cash","name":"Cash","type":"ASSET","currency":"BRL"}'
curl -s -X POST localhost:8080/api/v1/accounts -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' \
  -d '{"code":"equity","name":"Owner equity","type":"EQUITY","currency":"BRL"}'

# post a balanced entry (amounts in cents); repeat it with the same key to see the replay
curl -i -X POST localhost:8080/api/v1/journal-entries -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' -H 'Idempotency-Key: capital-2026-0001' \
  -d '{"description":"Initial capital","postings":[
        {"accountId":"<cash id>","direction":"DEBIT","amount":100000,"currency":"BRL"},
        {"accountId":"<equity id>","direction":"CREDIT","amount":100000,"currency":"BRL"}]}'
```

| Client | Secret (development only) | Scopes |
|---|---|---|
| `ledger-admin` | `ledger-admin-dev-secret` | read, write, admin |
| `ledger-teller` | `ledger-teller-dev-secret` | read, write |
| `ledger-auditor` | `ledger-auditor-dev-secret` | read |

All ports listen on `127.0.0.1` only. Passwords and client secrets are development defaults;
`.env.example` lists the values you can override.

### API

| Method | Path | Scope | |
|---|---|---|---|
| `POST` | `/api/v1/accounts` | `ledger:admin` | Open an account |
| `GET` | `/api/v1/accounts?after=&limit=` | `ledger:read` | List accounts by code |
| `GET` | `/api/v1/accounts/{id}` | `ledger:read` | Account and balance |
| `GET` | `/api/v1/accounts/{id}/postings?after=&limit=` | `ledger:read` | Statement |
| `POST` | `/api/v1/journal-entries` | `ledger:write` | Post an entry (`Idempotency-Key`) |
| `GET` | `/api/v1/journal-entries/{id}` | `ledger:read` | Entry and its postings |
| `POST` | `/api/v1/journal-entries/{id}/reversal` | `ledger:write` | Reverse an entry (`Idempotency-Key`) |

## Tests

```bash
./gradlew check        # needs Docker for Testcontainers
```

- **Domain** — balancing per currency, normal sides, overdraft rules, overflow, reversal.
- **Use cases** — idempotent replay, reused keys, retries after a lock conflict, giving up,
  a duplicate that lost the race, with in-memory ports.
- **Integration** — the whole API against PostgreSQL 18 in a container: HTTP status codes,
  problem details, scopes, pagination, reversals and duplicates.
- **Concurrency** — 60 transfers from 16 threads on the same two accounts end with exact
  balances and a gap-free `balance_after` sequence; 16 simultaneous requests with one
  `Idempotency-Key` produce exactly one entry.
- **Database guards** — raw SQL cannot commit an unbalanced entry or rewrite history.
- **Security** — real RS256 tokens rejected for wrong issuer, audience, expiry or signing key.
- **Architecture** — ArchUnit keeps the domain and use cases free of Spring and JDBC.

CI also enforces formatting (google-java-format), 85% line coverage on the domain and
use-case layers, runs CodeQL, and brings the Compose stack up to run
[`scripts/smoke.sh`](scripts/smoke.sh) with real Keycloak tokens.

## License

[MIT](LICENSE)
