package dev.kaantopcu.kasa.postgres;

import dev.kaantopcu.kasa.core.ledger.LedgerStore;
import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;

public final class EmptyLedgerTables implements BeforeEachCallback, AfterEachCallback {

    private static final String EMPTY_TABLES = """
            TRUNCATE kasa.hold_settlements, kasa.holds, kasa.entries, kasa.transactions,
                     kasa.held_accounts, kasa.account_status_changes, kasa.accounts, kasa.chain_records
            """;

    public static LedgerStore store() {
        return new PostgresLedgerStore(ReusedConnection.DATA_SOURCE);
    }

    @Override
    public void beforeEach(ExtensionContext context) throws SQLException {
        empty();
    }

    @Override
    public void afterEach(ExtensionContext context) throws SQLException {
        empty();
    }

    private static void empty() throws SQLException {
        try (Connection connection = TestDatabase.migrated().getConnection();
             Statement statement = connection.createStatement()) {
            statement.execute(EMPTY_TABLES);
        }
    }

    private static final class ReusedConnection {

        private static final DataSource DATA_SOURCE = reusingOneConnection();

        private static DataSource reusingOneConnection() {
            try {
                return OneConnectionDataSource.over(TestDatabase.migrated());
            } catch (SQLException e) {
                throw new IllegalStateException("Could not connect to the test database", e);
            }
        }
    }
}
