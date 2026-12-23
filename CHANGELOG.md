# Changelog

Changes that matter to users of Kasa. The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/).

Before `1.0`, a new last number (`0.1.x`) is compatible with the version before it. A new middle number (`0.x.0`) marks
a larger step and may change the API.

## [0.2.0] - 2026-12-23

Kasa can now keep the ledger in PostgreSQL. Most code written for 0.1 works without changes; read **Changed** below
before you update, because one change is breaking and some input is now rejected.

### Added

- `kasa-postgres`, a new module that keeps the ledger in PostgreSQL 15 or later: pass a `PostgresLedgerStore` to a
  `StoreLedger` and the ledger works as it does in memory. Many threads and applications can use the same ledger:
  writes wait for their turn and reads never wait for them. An application that hangs in the middle of a write loses
  its turn after 10 seconds, and that write records nothing. You create its tables with the SQL scripts in the jar,
  and the database user of your application needs permission only to read and insert, as the README shows.
- `StoreLedger`, a ledger that keeps its data in a `LedgerStore`, and the storage interfaces `LedgerStore`,
  `ReadStore` and `WriteStore` with the records they use. They are for writing a new kind of storage
  and may change before 1.0. `InMemoryLedger` is now a `StoreLedger` and works as before.

### Changed

- Recording times keep only microseconds, as PostgreSQL does, so a transaction read back from a database has the
  same hash.
- The content hashed for each transaction now starts with its kind, so that account changes can join the hash
  chain without being mistaken for transactions. It also has the value date the caller asked for, which can be none.
  The same transaction gets a different hash than in 0.1.
- The hash chain also holds changes to accounts: each opening with the whole definition, including the balance
  policy, each status change and each account becoming a held account. `verifyChain()` finds them changed, removed or
  reordered, as it does for transactions. Opening an account that is already open or setting the status it already
  has adds nothing to the chain.
- `verifyChain()` also compares the balances and holds stored in PostgreSQL with the records in the chain, and finds
  the ones changed or removed by hand.
- Account ids and the keys given to `post` and `placeHold` have at most 255 characters. Ids, keys and descriptions
  that contain a NUL character or half of a surrogate pair, such as an emoji cut in two, are rejected with an
  `IllegalArgumentException`. PostgreSQL cannot store them, so the ledger in memory rejects them too.
- Value dates must be between the years 1 and 9999. PostgreSQL cannot keep every date outside them.
- **Breaking:** `verifyChain()` returns a `BrokenRecord` instead of the idempotency key of a transaction: the position
  of the first broken record in the chain, which is not always a transaction, and the reason. Code that only checks
  whether the result is empty works as before. `ReadStore.chain()` returns `ChainRecord`s.

## [0.1.1] - 2026-12-15

A compatible update: code written for 0.1.0 works without changes, and the same transactions get the same hashes.

### Added

- `BalancePolicy.spendable(balance)` returns the most that can leave an account with that balance, or empty if there
  is no limit.

### Changed

- `verifyChain` is about 14% faster on a ledger of 100,000 transactions.
- The rules of the ledger are now separate from how it stores data, in preparation for PostgreSQL. This is internal:
  behaviour and error types stay the same.

## [0.1.0] - 2026-11-18

The first release: an in-memory double-entry ledger with idempotency keys, reversals, refunds, holds, balance policies,
account status, statements, trial balance and a SHA-256 audit chain.

[0.2.0]: https://github.com/kaantpcc/kasa/compare/v0.1.1...v0.2.0
[0.1.1]: https://github.com/kaantpcc/kasa/compare/v0.1.0...v0.1.1
[0.1.0]: https://github.com/kaantpcc/kasa/releases/tag/v0.1.0
