package dev.kaantopcu.kasa.postgres;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;

import static dev.kaantopcu.kasa.postgres.SchemaFixture.count;
import static dev.kaantopcu.kasa.postgres.SchemaFixture.execute;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TransactionsTest {

    private static final String WRITE_PROBE = "INSERT INTO transactions_probe (value) VALUES ('written')";
    private static final String COUNT_PROBES = "SELECT count(*) FROM transactions_probe";

    private final DataSource database = TestDatabase.migrated();
    private final Transactions transactions = new Transactions(database);

    @BeforeEach
    void createProbeTable() throws SQLException {
        try (Connection connection = database.getConnection()) {
            execute(connection, "CREATE TABLE transactions_probe (value text NOT NULL)");
        }
    }

    @AfterEach
    void dropProbeTable() throws SQLException {
        try (Connection connection = database.getConnection()) {
            execute(connection, "DROP TABLE transactions_probe");
        }
    }

    @Test
    void commitsWorkThatSucceeds() throws SQLException {
        transactions.inTransaction(connection -> execute(connection, WRITE_PROBE));

        assertThat(probes()).isEqualTo(1);
    }

    @Test
    void rollsBackAndRethrowsWhenWorkThrows() throws SQLException {
        IllegalStateException failure = new IllegalStateException("rule broken");

        assertThatThrownBy(() -> transactions.inTransaction(connection -> {
            execute(connection, WRITE_PROBE);
            throw failure;
        })).isSameAs(failure);
        assertThat(probes()).isZero();
    }

    @Test
    void reportsFailedStatementAsStoreFailure() throws SQLException {
        assertThatThrownBy(() -> transactions.inTransaction(connection -> {
            execute(connection, WRITE_PROBE);
            execute(connection, "INSERT INTO transactions_probe (value) VALUES (NULL)");
        })).isInstanceOf(PostgresStoreException.class).hasCauseInstanceOf(SQLException.class);
        assertThat(probes()).isZero();
    }

    @Test
    void reportsUnreachableDatabaseAsStoreFailure() {
        DataSource wrongPassword = TestDatabase.dataSourceWithPassword("wrong");

        assertThatThrownBy(() -> new Transactions(wrongPassword).inTransaction(connection -> {
        })).isInstanceOf(PostgresStoreException.class).hasCauseInstanceOf(SQLException.class);
    }

    @Test
    void endsTransactionOnConnectionThatStaysOpen() throws SQLException {
        try (Connection connection = database.getConnection()) {
            assertThatThrownBy(() -> Transactions.commitOrRollBack(connection, open -> {
                execute(open, WRITE_PROBE);
                throw new IllegalStateException("rule broken");
            })).isInstanceOf(IllegalStateException.class);

            assertThat(count(connection, COUNT_PROBES)).isZero();
        }
    }

    @Test
    void keepsRollbackFailureNextToOriginalFailure() throws SQLException {
        Connection connection = database.getConnection();

        assertThatThrownBy(() -> Transactions.commitOrRollBack(connection, Connection::close))
                .isInstanceOf(SQLException.class)
                .satisfies(failure -> assertThat(failure.getSuppressed()).hasSize(1));
    }

    @Test
    void restoresAutoCommitOfConnectionAfterWork() throws SQLException {
        try (Connection connection = database.getConnection()) {
            Transactions.commitOrRollBack(connection, open -> execute(open, WRITE_PROBE));

            assertThat(connection.getAutoCommit()).isTrue();
        }
    }

    @Test
    void restoresAutoCommitOfConnectionAfterFailure() throws SQLException {
        try (Connection connection = database.getConnection()) {
            assertThatThrownBy(() -> Transactions.commitOrRollBack(connection, open -> {
                throw new IllegalStateException("rule broken");
            })).isInstanceOf(IllegalStateException.class);

            assertThat(connection.getAutoCommit()).isTrue();
        }
    }

    @Test
    void readsEverythingFromOneSnapshot() throws SQLException {
        List<Long> counts = transactions.inReadOnlyTransaction(connection -> {
            long before = count(connection, COUNT_PROBES);
            writeProbeOnOtherConnection();
            return List.of(before, count(connection, COUNT_PROBES));
        });

        assertThat(counts).containsExactly(0L, 0L);
        assertThat(probes()).isEqualTo(1);
    }

    @Test
    void refusesToWriteInReadOnlyTransaction() {
        assertThatThrownBy(() -> transactions.inReadOnlyTransaction(connection -> {
            execute(connection, WRITE_PROBE);
            return null;
        }))
                .isInstanceOf(PostgresStoreException.class)
                .cause()
                .isInstanceOfSatisfying(SQLException.class, e -> assertThat(e.getSQLState()).isEqualTo("25006"));
    }

    private void writeProbeOnOtherConnection() throws SQLException {
        try (Connection other = database.getConnection()) {
            execute(other, WRITE_PROBE);
        }
    }

    private long probes() throws SQLException {
        try (Connection connection = database.getConnection()) {
            return count(connection, COUNT_PROBES);
        }
    }
}
