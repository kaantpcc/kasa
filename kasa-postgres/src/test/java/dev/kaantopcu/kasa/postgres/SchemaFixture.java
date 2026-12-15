package dev.kaantopcu.kasa.postgres;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

final class SchemaFixture {

    static final String CHECK_VIOLATION = "23514";
    static final String UNIQUE_VIOLATION = "23505";
    static final String FOREIGN_KEY_VIOLATION = "23503";

    static final OffsetDateTime RECORDED_AT = OffsetDateTime.parse("2026-12-15T10:00:00Z");
    static final LocalDate VALUE_DATE = LocalDate.parse("2026-12-15");
    static final String INSERT_CHAIN_RECORD =
            "INSERT INTO kasa.chain_records (position, kind, recorded_at, previous_hash, hash) VALUES (?, ?, ?, ?, ?)";
    static final String INSERT_ACCOUNT = "INSERT INTO kasa.accounts "
            + "(position, id, currency, normal_balance, balance_policy, overdraft_limit) VALUES (?, ?, ?, ?, ?, ?)";
    static final String INSERT_TRANSACTION = "INSERT INTO kasa.transactions "
            + "(position, idempotency_key, requested_value_date, value_date, description, refund_of) "
            + "VALUES (?, ?, ?, ?, ?, ?)";

    private static final DataSource DATABASE = TestDatabase.migrated();

    private SchemaFixture() {
    }

    static String hashAt(long position) {
        return "%064x".formatted(position);
    }

    static void inRolledBackTransaction(SqlWork work) throws SQLException {
        try (Connection connection = DATABASE.getConnection()) {
            connection.setAutoCommit(false);
            try {
                work.run(connection);
            } finally {
                connection.rollback();
            }
        }
    }

    static void assertRejected(String sqlState, SqlWork work) {
        assertThatThrownBy(() -> inRolledBackTransaction(work))
                .isInstanceOfSatisfying(SQLException.class, e -> assertThat(e.getSQLState()).isEqualTo(sqlState));
    }

    static void insertChainRecord(Connection connection, long position, String kind) throws SQLException {
        execute(connection, INSERT_CHAIN_RECORD, position, kind, RECORDED_AT, hashAt(position - 1), hashAt(position));
    }

    static void openAccount(Connection connection, long position, String id) throws SQLException {
        insertChainRecord(connection, position, "account-opened");
        execute(connection, INSERT_ACCOUNT, position, id, "TRY", "CREDIT", "unlimited", null);
    }

    static void postTransaction(Connection connection, long position, String key) throws SQLException {
        insertChainRecord(connection, position, "transaction");
        execute(connection, INSERT_TRANSACTION, position, key, null, VALUE_DATE, null, null);
    }

    static void execute(Connection connection, String sql, Object... values) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            for (int i = 0; i < values.length; i++) {
                statement.setObject(i + 1, values[i]);
            }
            statement.executeUpdate();
        }
    }

    static long count(Connection connection, String query) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(query);
             ResultSet result = statement.executeQuery()) {
            result.next();
            return result.getLong(1);
        }
    }
}
