package dev.kaantopcu.kasa.postgres;

import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SchemaTest {

    private static final String CHECK_VIOLATION = "23514";
    private static final String UNIQUE_VIOLATION = "23505";
    private static final String GENESIS = "0".repeat(64);
    private static final String FIRST_HASH = "a".repeat(64);
    private static final String SECOND_HASH = "b".repeat(64);

    private final DataSource database = TestDatabase.migrated();

    @Test
    void createsTablesInKasaSchema() throws SQLException {
        assertThat(tablesInKasaSchema()).containsExactlyInAnyOrder("flyway_schema_history", "chain_records");
    }

    @Test
    void rejectsUnknownKindOfChainRecord() {
        assertThatThrownBy(() -> inRolledBackTransaction(connection ->
                insertChainRecord(connection, 1, "payment", GENESIS, FIRST_HASH)))
                .isInstanceOfSatisfying(SQLException.class, e -> assertThat(e.getSQLState()).isEqualTo(CHECK_VIOLATION));
    }

    @Test
    void rejectsHashThatIsNotLowercaseHex() {
        assertThatThrownBy(() -> inRolledBackTransaction(connection ->
                insertChainRecord(connection, 1, "account-opened", GENESIS, "A".repeat(64))))
                .isInstanceOfSatisfying(SQLException.class, e -> assertThat(e.getSQLState()).isEqualTo(CHECK_VIOLATION));
    }

    @Test
    void rejectsSecondRecordLinkedToSamePreviousRecord() {
        assertThatThrownBy(() -> inRolledBackTransaction(connection -> {
            insertChainRecord(connection, 1, "account-opened", GENESIS, FIRST_HASH);
            insertChainRecord(connection, 2, "account-opened", GENESIS, SECOND_HASH);
        })).isInstanceOfSatisfying(SQLException.class, e -> assertThat(e.getSQLState()).isEqualTo(UNIQUE_VIOLATION));
    }

    private List<String> tablesInKasaSchema() throws SQLException {
        try (Connection connection = database.getConnection();
             PreparedStatement statement = connection.prepareStatement(
                     "SELECT table_name FROM information_schema.tables WHERE table_schema = 'kasa'");
             ResultSet result = statement.executeQuery()) {
            List<String> tables = new ArrayList<>();
            while (result.next()) {
                tables.add(result.getString("table_name"));
            }
            return tables;
        }
    }

    private void inRolledBackTransaction(SqlWork work) throws SQLException {
        try (Connection connection = database.getConnection()) {
            connection.setAutoCommit(false);
            try {
                work.run(connection);
            } finally {
                connection.rollback();
            }
        }
    }

    private static void insertChainRecord(Connection connection, long position, String kind, String previousHash,
                                          String hash) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO kasa.chain_records (position, kind, recorded_at, previous_hash, hash) VALUES (?, ?, ?, ?, ?)")) {
            statement.setLong(1, position);
            statement.setString(2, kind);
            statement.setTimestamp(3, Timestamp.from(Instant.parse("2026-12-15T10:00:00Z")));
            statement.setString(4, previousHash);
            statement.setString(5, hash);
            statement.executeUpdate();
        }
    }

    @FunctionalInterface
    private interface SqlWork {
        void run(Connection connection) throws SQLException;
    }
}
