package dev.kaantopcu.kasa.postgres;

import dev.kaantopcu.kasa.core.ledger.LedgerStore;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;

public final class TestLedgerDatabase {

    private static final String EMPTY_TABLES = """
            TRUNCATE kasa.hold_settlements, kasa.holds, kasa.entries, kasa.transactions,
                     kasa.held_accounts, kasa.account_status_changes, kasa.accounts, kasa.chain_records
            """;

    private TestLedgerDatabase() {
    }

    public static LedgerStore emptyLedgerStore() {
        empty();
        return new PostgresLedgerStore(TestDatabase.migrated());
    }

    public static void empty() {
        try (Connection connection = TestDatabase.migrated().getConnection();
             Statement statement = connection.createStatement()) {
            statement.execute(EMPTY_TABLES);
        } catch (SQLException e) {
            throw new IllegalStateException("Could not empty the ledger tables", e);
        }
    }
}
