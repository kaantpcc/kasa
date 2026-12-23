# Kasa

**A double-entry ledger library for Java.** Kasa keeps an append-only record of every money movement in your
application and computes balances from it, with idempotent posting, holds, refunds, reversals, statements and a
tamper-evident hash chain.

[![CI](https://github.com/kaantpcc/kasa/actions/workflows/ci.yml/badge.svg?branch=main)](https://github.com/kaantpcc/kasa/actions/workflows/ci.yml)
[![Quality Gate](https://sonarcloud.io/api/project_badges/measure?project=kaantpcc_kasa&metric=alert_status)](https://sonarcloud.io/summary/new_code?id=kaantpcc_kasa)
[![Coverage](https://sonarcloud.io/api/project_badges/measure?project=kaantpcc_kasa&metric=coverage)](https://sonarcloud.io/summary/new_code?id=kaantpcc_kasa)
[![Maven Central](https://img.shields.io/maven-central/v/dev.kaantopcu.kasa/kasa-core)](https://central.sonatype.com/artifact/dev.kaantopcu.kasa/kasa-core)
[![kasa-core Javadoc](https://img.shields.io/maven-central/v/dev.kaantopcu.kasa/kasa-core?label=kasa-core%20javadoc&color=brightgreen)](https://javadoc.io/doc/dev.kaantopcu.kasa/kasa-core)
[![kasa-postgres Javadoc](https://img.shields.io/maven-central/v/dev.kaantopcu.kasa/kasa-postgres?label=kasa-postgres%20javadoc&color=brightgreen)](https://javadoc.io/doc/dev.kaantopcu.kasa/kasa-postgres)
[![Java 21+](https://img.shields.io/badge/Java-21%2B-blue)](#installation)
[![License](https://img.shields.io/badge/License-Apache_2.0-blue.svg)](LICENSE)

> **Status:** `0.2.0` is the latest release ([changelog](CHANGELOG.md)). It keeps the ledger in memory or in
> PostgreSQL. The API may still change before `1.0`.

## Contents

- [Why Kasa?](#why-kasa)
- [Features](#features)
- [Installation](#installation)
- [Quickstart](#quickstart)
- [PostgreSQL storage](#postgresql-storage)
- [Core concepts](#core-concepts)
- [Guide](#guide)
- [Errors](#errors)
- [Thread safety and time](#thread-safety-and-time)
- [Performance](#performance)
- [Quality](#quality)
- [Limitations](#limitations)
- [Roadmap](#roadmap)
- [Contributing](#contributing)
- [License](#license)

## Why Kasa?

Most applications that hold a balance (a marketplace, a wallet, loyalty points, prepaid credit) start with a
`balance` column and an `UPDATE`. Over time the same problems appear:

| Problem | What happens |
|---|---|
| **No history** | Nobody can explain why a balance is 350. |
| **Double processing** | A client times out, retries, and the money moves twice. |
| **Money from nowhere** | One side of a transfer is written, the other is not, and the books no longer add up. |
| **Silent edits** | A wrong row is fixed in place and the audit trail is gone. |

Banks solved these decades ago with double-entry bookkeeping, idempotent requests, holds and reversals. Kasa
packages those rules as a plain Java library you can embed in any application, with no framework and no
runtime dependencies.

## Features

- **Double-entry transactions.** Every transaction balances in each currency; money is never created or lost.
- **Append-only ledger.** Nothing is updated or deleted. Mistakes are corrected with reversals and refunds.
- **Balances you can recompute.** A balance changes only when an entry is recorded, and always equals the sum of the
  account's entries.
- **Idempotency.** Every transaction has a caller-chosen key. Retrying the same request records it only once.
- **Safe money arithmetic.** `Money` is `BigDecimal` plus `Currency`, fixed to the currency's decimal places,
  with no silent rounding and no mixing of currencies.
- **Balance policies.** Per account: unlimited, non-negative, or an overdraft limit.
- **Account status.** Open, frozen (can receive but not send) and closed (only with a zero balance).
- **Holds.** Put money aside, then capture all or part of it, or release it. Each hold is settled once.
- **Refunds and reversals.** Partial refunds are limited to what the original moved; a reversal cancels a
  transaction with its original value date.
- **Account hierarchy.** Ids such as `seller:42:wallet` let you sum a whole branch.
- **Queries.** Point-in-time balances, statements for half-open periods, and a trial balance.
- **Audit hash chain.** Transactions and account changes are chained with SHA-256; `verifyChain()` finds the first
  record altered outside the ledger, and stored balances and holds that do not match the records.
- **PostgreSQL storage.** The optional `kasa-postgres` module keeps the ledger in your own database, where many
  threads and applications can use it at once.
- **Thread-safe and fast.** Posting, balance reads, active holds and branch balances do not slow down as the
  ledger grows.

## Installation

Kasa needs **Java 21 or newer**. `kasa-core` has no runtime dependencies. To keep the ledger in PostgreSQL, also add
[`kasa-postgres`](#postgresql-storage).

Maven:

```xml
<dependency>
    <groupId>dev.kaantopcu.kasa</groupId>
    <artifactId>kasa-core</artifactId>
    <version>0.2.0</version>
</dependency>
```

Gradle:

```kotlin
implementation("dev.kaantopcu.kasa:kasa-core:0.2.0")
```

## Quickstart

A customer pays a seller 100 TRY, and the payment is then reversed:

```java
var ledger = new InMemoryLedger(Clock.systemUTC());
var lira = Currency.getInstance("TRY");
var payments = Account.debitNormal("customer-payments", lira, BalancePolicy.unlimited());
var wallet = Account.creditNormal("seller:42:wallet", lira, BalancePolicy.nonNegative());
ledger.open(payments);
ledger.open(wallet);

ledger.post(Transaction.builder("order-1")
        .debit(payments, Money.of("100.00", "TRY"))
        .credit(wallet, Money.of("100.00", "TRY"))
        .build());
ledger.balance(wallet).amount();   // 100.00

ledger.reverse("order-1");
ledger.balance(wallet).amount();   // 0.00
```

All types come from three packages: `dev.kaantopcu.kasa.core.money`, `dev.kaantopcu.kasa.core.account` and
`dev.kaantopcu.kasa.core.ledger`.

## PostgreSQL storage

`InMemoryLedger` forgets everything when the process stops. `kasa-postgres` keeps the same ledger in your own
PostgreSQL database, version 15 or later, in a schema named `kasa` next to the tables of your application.

**1. Add the module**, with the same version as `kasa-core`. You also need the PostgreSQL JDBC driver,
`org.postgresql:postgresql`.

```xml
<dependency>
    <groupId>dev.kaantopcu.kasa</groupId>
    <artifactId>kasa-postgres</artifactId>
    <version>0.2.0</version>
</dependency>
```

**2. Create the tables, once per database.** Kasa never creates them itself. The SQL scripts are in the jar under
`kasa/schema`. Run them as a database user that may create schemas, in one of two ways.

By hand, in version order:

```shell
jar xf kasa-postgres-0.2.0.jar kasa/schema
psql --single-transaction -v ON_ERROR_STOP=1 -f kasa/schema/V1__create_tables.sql your_database
```

Or with [Flyway](https://github.com/flyway/flyway). Give Kasa its own Flyway, so that its versions do not mix with
the migrations of your application:

```java
Flyway.configure()
        .dataSource(ownerDataSource)
        .schemas("kasa")
        .locations("classpath:kasa/schema")
        .load()
        .migrate();
```

**3. Let your application read and insert, and nothing else.** Kasa never updates or deletes a row, so the database
can refuse it to everyone who has the password of the application. Replace `shop_app` with its database user:

```sql
GRANT USAGE ON SCHEMA kasa TO shop_app;
GRANT SELECT, INSERT ON
    kasa.chain_records, kasa.accounts, kasa.account_status_changes, kasa.held_accounts,
    kasa.transactions, kasa.entries, kasa.holds, kasa.hold_settlements
TO shop_app;
```

**4. Use the ledger.** Pass the `DataSource` of your application, preferably a connection pool:

```java
Ledger ledger = new StoreLedger(new PostgresLedgerStore(dataSource), Clock.systemUTC());
```

Everything else works as in the [quickstart](#quickstart).

### Running it in production

**Give reads their own connections.** Writes run one at a time, and a write that waits for its turn holds a
connection. Reads never wait for writes, but they cannot start without a connection either, so many payments at once
can use up a shared pool. Two pools avoid that:

```java
LedgerWriter writer = new StoreLedger(new PostgresLedgerStore(writePool), Clock.systemUTC());
LedgerReader reader = new StoreLedger(new PostgresLedgerStore(readPool), Clock.systemUTC());
```

In a test with 1,000 payments sent at once and a write pool of 10 connections, the slowest balance read took 7 to 8
seconds with a shared pool, and about 40 ms with a separate one.

**Retry with the same key.** When the database fails, the ledger throws `PostgresStoreException`. If the connection is
lost at the moment a write is saved, you cannot know whether it was recorded. Send it again with the same key: it is
recorded at most once.

**Do not expect one transaction for both.** The ledger commits its own database transaction, so a payment cannot be
committed or rolled back together with the rows of your application. Save the key with your order before you post, and
post again with it if you are not sure.

**Limit how long a write may wait, if you need to.** By default it waits for its turn as long as it takes; PostgreSQL's
`lock_timeout` sets a limit. An application that hangs in the middle of a write loses its turn after 10 seconds, or
after your own `idle_in_transaction_session_timeout`.

## Core concepts

### Money

`Money` is an amount in one currency. It always has exactly as many decimal places as the currency defines, so
`10` TRY and `10.00` TRY are equal, and `10.001` TRY is rejected instead of rounded.

```java
var price = Money.of("1000.00", "TRY");
var fee = price.multiply(new BigDecimal("0.10"), RoundingMode.HALF_EVEN);   // 100.00, rounding is explicit
price.subtract(fee);                                                       // 900.00
Money.of("100.00", "TRY").allocate(3);                                     // [33.34, 33.33, 33.33]
Money.of("1.00", "TRY").add(Money.of("1.00", "EUR"));                      // CurrencyMismatchException
```

### Accounts and normal balance

An `Account` is a definition: an id, a currency, a normal balance and a balance policy. It holds no money
itself; the ledger computes its balance from the entries posted to it.

The **normal balance** is the side that increases the account:

| Normal balance | Typical accounts | Increased by |
|---|---|---|
| Debit (`Account.debitNormal`) | assets and expenses: bank account, customer payments | debits |
| Credit (`Account.creditNormal`) | liabilities, equity and income: seller wallet, commission income | credits |

Balances are always reported in the account's normal direction, so a funded wallet shows a positive balance.
You can also build an account with its record constructor:
`new Account(new AccountId("bank:main"), lira, Side.DEBIT, BalancePolicy.unlimited())`.

### Balance policies

Every account chooses how far its balance may go below zero. There is no default.

```java
BalancePolicy.unlimited();                              // system accounts
BalancePolicy.nonNegative();                            // wallets: never below zero
BalancePolicy.overdraft(Money.of("500.00", "TRY"));     // down to -500.00
```

A transaction that would break a policy is rejected with `InsufficientFundsException` and nothing is recorded.
To find out beforehand how much can leave an account, ask its policy:

```java
wallet.balancePolicy().spendable(ledger.balance(wallet));   // Optional.empty() when there is no limit
```

### Transactions and idempotency keys

A `Transaction` is a balanced set of entries with a key you choose, usually the id of the business event:

```java
var sale = Transaction.builder("order-123")
        .debit(payments, price)
        .credit(wallet, price.subtract(fee))
        .credit(commission, fee)
        .description("Order 123")
        .build();                  // UnbalancedTransactionException if debits and credits differ

ledger.post(sale);
ledger.post(sale);                 // a retry with the same key and content has no effect
```

Posting a *different* transaction with a key that was already used throws `IdempotencyKeyConflictException`.
A transaction can also carry a value date (`.valueDate(LocalDate)`) between the years 1 and 9999; without one, the
ledger uses the recording date.

The ledger names the transactions it creates by adding `:reversal`, `:capture` or `:release` to your key, so
keys that **end** with one of these suffixes are reserved: `post` and `placeHold` reject them with an
`IllegalArgumentException`. You can still read those transactions, for example with
`ledger.posted("order-1:reversal")`.

Keys and account ids have at most 255 characters. Keys, ids and descriptions can be in any language and contain
emoji, but not a NUL character or half of an emoji, which is what remains when text is cut at a fixed length. Kasa
rejects these with an `IllegalArgumentException` before anything is recorded, because a database cannot store them.

## Guide

### Account lifecycle

```java
ledger.open(wallet);       // opening again with the same definition has no effect
ledger.freeze(wallet);     // can still receive money, cannot send
ledger.unfreeze(wallet);
ledger.close(wallet);      // only with a zero balance; cannot be undone
ledger.status(wallet);     // OPEN, FROZEN or CLOSED
```

### Refunds

A refund is a transaction that points to the original with `refundOf`. The ledger makes sure that, together
with earlier refunds, it never gives back more to any account than the original moved:

```java
ledger.post(Transaction.builder("refund-123-1")
        .debit(wallet, Money.of("90.00", "TRY"))
        .debit(commission, Money.of("10.00", "TRY"))
        .credit(payments, Money.of("100.00", "TRY"))
        .refundOf("order-123")
        .build());
```

If a refund is later reversed, or partly given back with a refund of its own, that money counts as not refunded
any more, so it can be refunded again.

### Reversals

`reverse` cancels a transaction by posting its exact opposite with the key `<key>:reversal` and the original's
value date. The original stays in the ledger. A reversal counts as a full refund, so a transaction that was
already partly refunded cannot be reversed (`RefundExceedsOriginalException`). A reversal itself cannot be
reversed (`IllegalArgumentException`); to apply the original again, post it with a new key.

```java
ledger.reverse("order-1");
ledger.posted("order-1:reversal");   // Optional[PostedTransaction[...]]
```

### Holds

A hold sets money aside, for example while a payout is in progress. A `HoldableAccount` pairs an available
account with a held account; open it with `openHoldable`:

```java
var seller = new HoldableAccount(
        Account.creditNormal("seller:42:wallet", lira, BalancePolicy.nonNegative()),
        Account.creditNormal("seller:42:held", lira, BalancePolicy.nonNegative()));
ledger.openHoldable(seller);

ledger.placeHold(new Hold(new IdempotencyKey("payout-7"), seller, Money.of("500.00", "TRY")));
ledger.balance(seller.available());   // 500.00 less: it can no longer be spent
ledger.totalBalance(seller);          // unchanged: the money still belongs to the seller
ledger.activeHolds(seller);           // [Hold[key=payout-7, ...]]

ledger.captureHold("payout-7", bank, Money.of("500.00", "TRY"));   // send it, or capture less and return the rest
// or: ledger.releaseHold("payout-7");                             // give it all back
```

A hold is settled exactly once. Repeating the same capture or release has no effect; settling it a different
way throws `HoldAlreadySettledException`. The held account changes only through these operations: posting to
it directly throws `HeldAccountPostingException`. It must also start empty (`HeldAccountNotEmptyException`),
and the available account cannot be closed while one of its holds is active (`ActiveHoldsException`), so held
money can always be captured or released.

### Account hierarchy

Account ids can be split into segments with `:`. `balanceUnder` sums every account in a branch:

```java
ledger.balanceUnder(new AccountId("seller:42"));   // seller:42:wallet + seller:42:held
```

The accounts in a branch must share a currency and a normal balance.

### Statements and point-in-time balances

All queries about the past use the time the ledger **recorded** each transaction. Recording times never go
backwards, so an answer about the past never changes later. Periods are half-open: `from` is included, `to` is
not, so consecutive periods never share or miss a transaction.

```java
Statement statement = ledger.statement(wallet, startOfMonth, startOfNextMonth);
statement.openingBalance();
for (StatementLine line : statement.lines()) {
    line.recordedAt(); line.valueDate(); line.idempotencyKey(); line.description();
    line.entry();      line.balanceAfter();
}
statement.closingBalance();

ledger.balanceAsOf(wallet, endOfDay);   // counts transactions recorded before endOfDay
ledger.entries(wallet);                 // every entry, in recording order
```

### Trial balance

The trial balance lists the debit and credit totals of every account. In a correct ledger they are equal in
every currency:

```java
TrialBalance trial = ledger.trialBalance(endOfDay);
trial.isBalanced();                // true
trial.totalDebits(lira);
trial.lines();                     // one TrialBalanceLine per account
```

### Audit hash chain

Every transaction and every change to an account is stored with a SHA-256 hash of its content and of the previous
record's hash. Changing a record breaks its own hash, and removing or moving one breaks the link after it:

```java
ledger.verifyChain();   // Optional.empty() when intact, otherwise where the first broken record is and why
ledger.posted("order-123").map(PostedTransaction::hash);
```

PostgreSQL storage also keeps balances and holds next to the records, so that reading them stays fast.
`verifyChain()` compares these with the records too, so a balance edited by hand is found even though the chain
itself is intact. Reading a balance does not run this check. Run `verifyChain()` regularly, for example every night:
it reads the whole ledger, but in PostgreSQL writes do not wait for it.

The chain cannot protect itself from someone who can change the whole database. They can recompute every hash after an
edit, or remove the newest records, and `verifyChain()` finds nothing wrong. To notice that, regularly save the hash of
a recent transaction somewhere they cannot change, and later check that `posted` still returns the same hash.

### Depending on the smallest interface

`Ledger` combines three interfaces. Give each part of your application only what it needs:

| Interface | Methods |
|---|---|
| `AccountAdministration` | `open`, `openHoldable`, `freeze`, `unfreeze`, `close` |
| `LedgerWriter` | `post`, `placeHold`, `captureHold`, `releaseHold`, `reverse` |
| `LedgerReader` | `balance`, `balanceAsOf`, `entries`, `statement`, `totalBalance`, `activeHolds`, `balanceUnder`, `trialBalance`, `status`, `posted`, `verifyChain` |

Methods that take an `IdempotencyKey` also accept a `String`, for example `ledger.reverse("order-1")`.

## Errors

Kasa checks every rule before it writes anything: **when a rule is broken, nothing has been recorded.** Only a failing
database can leave a doubt, and [repeating the call with the same key](#running-it-in-production) settles it.
No method accepts or returns `null`; a value that may be missing is an `Optional`.

Rejections that depend on the state of the ledger extend the sealed `LedgerException`:

| Exception | Thrown when |
|---|---|
| `InsufficientFundsException` | A transaction would break an account's balance policy. |
| `IdempotencyKeyConflictException` | A key is reused for a different transaction. |
| `AccountNotOpenException` | An account, or every account under a branch, has not been opened. |
| `AccountDefinitionConflictException` | An account id is used with a different definition from the one it was opened with. |
| `AccountFrozenException` | Money would leave a frozen account. |
| `AccountClosedException` | Money would move on a closed account, or a closed account would be changed. |
| `NonZeroBalanceException` | An account with a non-zero balance is closed. |
| `TransactionNotFoundException` | No transaction or hold exists with the given key. |
| `RefundExceedsOriginalException` | A refund or reversal would give back more than the original moved. |
| `HoldAlreadySettledException` | A settled hold is settled a different way. |
| `HeldAccountPostingException` | A held account would change outside the hold operations. |
| `HeldAccountNotEmptyException` | An account that already holds money is about to become a held account. |
| `ActiveHoldsException` | An available account is closed while one of its holds is active. |

Invalid input is reported as an `IllegalArgumentException` subclass, such as `UnbalancedTransactionException`,
`InvalidEntryAmountException`, `CurrencyMismatchException`, `InvalidMoneyScaleException`,
`UnsupportedCurrencyException` and `MixedNormalBalanceException`.

```java
try {
    ledger.post(payout);
} catch (InsufficientFundsException e) {
    // tell the user the balance is too low
} catch (LedgerException e) {
    // any other business rule
}
```

## Thread safety and time

`InMemoryLedger` is safe to share between threads. Writes run one at a time; reads run in parallel with each
other but never during a write, so a reader never sees half of a transaction. Every object it returns is
immutable.

With PostgreSQL storage, several applications can use the same ledger too. Writes still run one at a time. Every read
sees the ledger as it was at one moment and never waits for writes.

The ledger stamps each transaction with the `Clock` you give it. Use `Clock.systemUTC()` in production and a
fixed clock in tests:

```java
var ledger = new InMemoryLedger(Clock.fixed(Instant.parse("2026-01-01T09:00:00Z"), ZoneOffset.UTC));
```

If the clock moves backwards, the ledger reuses the last recorded time. A transaction without a value date gets
the recording date in the clock's time zone.

## Performance

### In memory

Measured with [JMH](https://github.com/openjdk/jmh) on a ledger of **100,000 recorded transactions**:

| Operation | Time per call | Grows with |
|---|---|---|
| `balance` | ~0.03 µs | nothing (constant) |
| `balanceAsOf` | ~0.04 µs | log of the account's entries |
| `post`, money in (sale) | ~2 µs | nothing (constant) |
| `post`, money out (payout, policy check) | ~2 µs | nothing (constant) |
| `entries` of an account with 1,000 entries | ~5 µs | the account's entries |
| `activeHolds` with 100,000 holds placed before | ~1 µs | the account's active holds |
| `balanceUnder` among 100,000 accounts | ~1 µs | the accounts in the branch |
| `verifyChain` | ~90 ms | all transactions (one SHA-256 each) |

Most of the cost of a post is the SHA-256 hash. Memory use is about 0.8 KB per recorded transaction with three
entries, so a million transactions need roughly 750 MB of heap. The numbers come from a desktop machine
(Windows 11, JDK 25) and should be read as orders of magnitude.

### In PostgreSQL

Time per call on ledgers of two sizes, one call at a time:

| Operation | 1,000 transactions | 1,000,000 transactions |
|---|---|---|
| `post` with two entries | ~14 ms | ~17 ms |
| `balance` | ~5 ms | ~5 ms |
| `balanceAsOf` | ~5 ms | ~6 ms |
| `balanceUnder` | ~4 ms | ~6 ms |
| `statement` with 1,000 lines | ~12 ms | ~11 ms |

A larger ledger is hardly slower; the differences are within the error of the measurement. Most of the time goes to the
trips between the application and the database, which ran in Docker on the same Windows machine, so expect other
numbers on your own servers.

Because writes run one at a time, they add up: 1,000 payments sent at once were recorded at 65 to 85 per second, and
the last one waited 12 to 15 seconds. Measure on your own servers if you expect many payments in the same second.

### Running the benchmarks

```bash
mvn package -DskipTests
java -jar kasa-benchmarks/target/benchmarks.jar -e PostgresBenchmark
```

The PostgreSQL benchmarks need a database they can fill with a million transactions. Start one that is thrown away
afterwards:

```bash
docker run -d --rm --name kasa-benchmark -e POSTGRES_PASSWORD=kasa -p 25432:5432 postgres:18
java -cp kasa-benchmarks/target/benchmarks.jar dev.kaantopcu.kasa.benchmarks.PostgresBenchmarkRunner
docker stop kasa-benchmark
```

The `kasa-benchmarks` module is not published.

## Quality

- **Tests:** unit tests, contract tests that the ledger must pass both in memory and on PostgreSQL, and property-based
  tests that run 200 seeded random scenarios of 50 operations each and check seven invariants after every
  step (the books balance, the hash chain is intact, policies hold, queries agree with each other, a rejection
  changes nothing, refunds stay within the original, held balances match active holds).
- **Coverage:** JaCoCo; the build fails below 95% line or branch coverage.
- **Mutation testing:** PIT on `kasa-core`; the build fails below a 95% mutation score (currently 99%).
- **Static analysis:** SonarQube Cloud quality gate on `main` and on pull requests from this repository.
- **CI:** the full build runs on Java 21 and Java 25 with PostgreSQL 18; the PostgreSQL tests also run on version 15.
- **Javadoc:** every public type and method is documented; a missing comment fails the build.

## Limitations

Kasa `0.2` is honest about what it does not do yet:

- **Writes run one at a time.** Every record holds the hash of the one before it, so two payments cannot be recorded at
  the same moment. See [Performance](#performance) for what that means with PostgreSQL.
- **It does not know who made a change.** The ledger records what happened and when. Keep the user in your own
  application, next to the key.
- **One capture per hold.** A hold is captured once (fully or partly, with the rest returned); multiple partial
  captures are not supported.
- **Refunds of a hold capture are not linked.** `refundOf` cannot point at a capture, because the money being
  returned did not leave through the capture itself. Post such a refund without `refundOf`.
- **`verifyChain` alone does not stop the owner of the database.** It cannot see a chain that was recomputed as a whole,
  or newest records that were removed; see [Audit hash chain](#audit-hash-chain).
- **Queries follow recording time.** There is no balance by value date.
- **No lookup by `AccountId`.** Reads take the `Account` definition.
- **`verifyChain` and `trialBalance` read every transaction** and take time proportional to the ledger size.

## Roadmap

- **0.3:** a Spring Boot REST service that runs with `docker compose up`.
- **Later:** payouts to banks with compensation (sagas), event publishing with an outbox, and end-of-day
  reconciliation.

Kasa is not a bank and does not hold real money, accept card payments or produce invoices and tax records. It
keeps the books for the money your application moves.

## Contributing

Bug reports, ideas and pull requests are welcome. Read [CONTRIBUTING.md](CONTRIBUTING.md) to build the project
and learn the design rules, and follow the [Code of Conduct](CODE_OF_CONDUCT.md). To report a security problem,
see [SECURITY.md](SECURITY.md); please do not open a public issue.

## License

Kasa is released under the [Apache License 2.0](LICENSE).
