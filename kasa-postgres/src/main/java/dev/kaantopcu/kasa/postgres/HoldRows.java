package dev.kaantopcu.kasa.postgres;

import dev.kaantopcu.kasa.core.account.Account;
import dev.kaantopcu.kasa.core.account.AccountId;
import dev.kaantopcu.kasa.core.account.HoldableAccount;
import dev.kaantopcu.kasa.core.ledger.Hold;
import dev.kaantopcu.kasa.core.ledger.HoldState;
import dev.kaantopcu.kasa.core.ledger.IdempotencyKey;
import dev.kaantopcu.kasa.core.money.Money;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

final class HoldRows {

    private static final String INSERT_HOLD = """
            INSERT INTO kasa.holds (idempotency_key, available_account_id, held_account_id, amount)
            VALUES (?, ?, ?, ?)
            ON CONFLICT (idempotency_key) DO NOTHING
            """;
    private static final String SETTLE = """
            INSERT INTO kasa.hold_settlements (hold_key, settled_by)
            SELECT h.idempotency_key, t.idempotency_key
            FROM kasa.holds h
            JOIN kasa.transactions t
              ON t.idempotency_key IN (h.idempotency_key || ':capture', h.idempotency_key || ':release')
            WHERE h.idempotency_key = ?
            RETURNING settled_by
            """;
    private static final String FIND = """
            SELECT h.available_account_id, h.held_account_id, h.amount,
                   NOT EXISTS (SELECT 1 FROM kasa.hold_settlements s WHERE s.hold_key = h.idempotency_key) AS active
            FROM kasa.holds h
            WHERE h.idempotency_key = ?
            """;
    private static final String COUNT_ACTIVE = """
            SELECT count(*) AS active_holds
            FROM kasa.holds h
            WHERE h.available_account_id = ?
              AND NOT EXISTS (SELECT 1 FROM kasa.hold_settlements s WHERE s.hold_key = h.idempotency_key)
            """;
    private static final String ACTIVE_ON = """
            SELECT h.idempotency_key, h.amount
            FROM kasa.holds h
            JOIN kasa.transactions t ON t.idempotency_key = h.idempotency_key
            WHERE h.available_account_id = ? AND h.held_account_id = ?
              AND NOT EXISTS (SELECT 1 FROM kasa.hold_settlements s WHERE s.hold_key = h.idempotency_key)
            ORDER BY t.position
            """;
    private static final String HOLDS_UNLIKE_THEIR_TRANSACTION = """
            SELECT placed.position
            FROM kasa.holds h
            JOIN kasa.transactions placed ON placed.idempotency_key = h.idempotency_key
            JOIN kasa.entries source ON source.transaction_position = placed.position AND source.line = 1
            JOIN kasa.entries target ON target.transaction_position = placed.position AND target.line = 2
            WHERE (h.available_account_id, h.amount, h.held_account_id, h.amount)
                      <> (source.account_id, source.amount, target.account_id, target.amount)
               OR NOT EXISTS (SELECT 1 FROM kasa.held_accounts m WHERE m.account_id = h.held_account_id)
            """;
    private static final String HOLDS_SETTLED_UNLIKE_THE_CHAIN = """
            SELECT coalesce(settling.position, placed.position)
            FROM kasa.holds h
            JOIN kasa.transactions placed ON placed.idempotency_key = h.idempotency_key
            LEFT JOIN kasa.transactions settling
                   ON settling.idempotency_key IN (h.idempotency_key || ':capture', h.idempotency_key || ':release')
            LEFT JOIN kasa.hold_settlements s ON s.hold_key = h.idempotency_key
            WHERE settling.idempotency_key IS DISTINCT FROM s.settled_by
            """;
    // An account can hold entries from before it became a held account, but its balance was zero by then. The first
    // hold on it is recorded just before the account is marked as held, so that record is checked too; only the last
    // entry counts, because money may have passed through the account within one transaction.
    private static final String PLACEMENTS_WITHOUT_HOLD = """
            SELECT placed.position
            FROM kasa.held_accounts m
            JOIN kasa.entries e ON e.account_id = m.account_id AND e.transaction_position >= m.position - 1
            JOIN kasa.transactions placed ON placed.position = e.transaction_position
            WHERE e.balance_after <> 0
              AND NOT EXISTS (SELECT 1 FROM kasa.entries later
                              WHERE later.transaction_position = e.transaction_position
                                AND later.account_id = e.account_id AND later.line > e.line)
              AND placed.idempotency_key NOT LIKE '%:capture'
              AND placed.idempotency_key NOT LIKE '%:release'
              AND NOT EXISTS (SELECT 1 FROM kasa.holds h WHERE h.idempotency_key = placed.idempotency_key)
            """;
    private static final String FIRST_WRONG_HOLD = "SELECT position FROM ("
            + HOLDS_UNLIKE_THEIR_TRANSACTION + "UNION ALL " + HOLDS_SETTLED_UNLIKE_THE_CHAIN + "UNION ALL "
            + PLACEMENTS_WITHOUT_HOLD + ") AS wrong_holds ORDER BY position LIMIT 1";

    private HoldRows() {
    }

    static List<Hold> activeOn(Sql sql, HoldableAccount account) {
        return sql.queryForList(ACTIVE_ON, row -> new Hold(new IdempotencyKey(row.getString("idempotency_key")), account,
                        new Money(row.getBigDecimal("amount"), account.available().currency())),
                account.available().id().value(), account.held().id().value());
    }

    static void insert(Sql sql, Hold hold) {
        HoldableAccount account = hold.account();
        sql.update(INSERT_HOLD, hold.key().value(), account.available().id().value(), account.held().id().value(),
                hold.amount().amount());
    }

    static void settle(Sql sql, Hold hold) {
        sql.queryForOne(SETTLE, row -> row.getString("settled_by"), hold.key().value())
                .orElseThrow(() -> new IllegalStateException(
                        "Hold %s has no capture or release to settle it".formatted(hold.key().value())));
    }

    static Optional<HoldState> find(Sql sql, IdempotencyKey key) {
        return sql.queryForOne(FIND, row -> stateOf(sql, key, row), key.value());
    }

    static int countActiveFrom(Sql sql, AccountId available) {
        return sql.queryForOne(COUNT_ACTIVE, row -> row.getInt("active_holds"), available.value()).orElseThrow();
    }

    static Optional<Long> firstWrongHold(Sql sql) {
        return sql.queryForOne(FIRST_WRONG_HOLD, row -> row.getLong("position"));
    }

    private static HoldState stateOf(Sql sql, IdempotencyKey key, ResultSet row) throws SQLException {
        Account available = AccountRows.definitionOf(sql, row.getString("available_account_id"));
        Account held = AccountRows.definitionOf(sql, row.getString("held_account_id"));
        Hold hold = new Hold(key, new HoldableAccount(available, held),
                new Money(row.getBigDecimal("amount"), available.currency()));
        return new HoldState(hold, row.getBoolean("active"));
    }
}
