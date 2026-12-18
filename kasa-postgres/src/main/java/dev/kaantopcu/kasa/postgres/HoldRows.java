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

    private static HoldState stateOf(Sql sql, IdempotencyKey key, ResultSet row) throws SQLException {
        Account available = AccountRows.definitionOf(sql, row.getString("available_account_id"));
        Account held = AccountRows.definitionOf(sql, row.getString("held_account_id"));
        Hold hold = new Hold(key, new HoldableAccount(available, held),
                new Money(row.getBigDecimal("amount"), available.currency()));
        return new HoldState(hold, row.getBoolean("active"));
    }
}
