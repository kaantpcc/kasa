package dev.kaantopcu.kasa.postgres;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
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
    private final Transactions impatient = new Transactions(TestDatabase.migratedWithOptions("-c lock_timeout=100ms"));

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

    @Test
    void makesWriteWaitWhileAnotherIsOpen() {
        transactions.inTransaction(connection ->
                assertThatThrownBy(() -> impatient.inTransaction(other -> execute(other, WRITE_PROBE)))
                        .isInstanceOf(PostgresStoreException.class)
                        .cause()
                        .isInstanceOfSatisfying(SQLException.class, e -> assertThat(e.getSQLState()).isEqualTo("55P03")));
    }

    @Test
    void letsNextWriteInAfterFailure() throws SQLException {
        try (Connection connection = database.getConnection()) {
            assertThatThrownBy(() -> Transactions.commitOrRollBack(connection, open -> {
                throw new IllegalStateException("rule broken");
            })).isInstanceOf(IllegalStateException.class);

            impatient.inTransaction(other -> execute(other, WRITE_PROBE));
        }

        assertThat(probes()).isEqualTo(1);
    }

    @Test
    void readsWithoutWaitingForOpenWrite() {
        transactions.inTransaction(connection -> {
            execute(connection, WRITE_PROBE);

            assertThat(impatient.<Long>inReadOnlyTransaction(other -> count(other, COUNT_PROBES))).isZero();
        });
    }

    @Test
    void seesLatestDataInWriteWhateverTheDatabaseDefaultIs() {
        Transactions onRepeatableRead = new Transactions(
                TestDatabase.migratedWithOptions("-c default_transaction_isolation=repeatable\\ read"));

        onRepeatableRead.inTransaction(connection -> {
            assertThat(count(connection, COUNT_PROBES)).isZero();
            writeProbeOnOtherConnection();
            assertThat(count(connection, COUNT_PROBES)).isEqualTo(1);
        });
    }

    @Test
    void letsNextWriteInWhenOpenOneHangs() throws SQLException {
        Transactions endedWhenIdle = new Transactions(
                TestDatabase.migratedWithOptions("-c idle_in_transaction_session_timeout=100ms"));

        assertThatThrownBy(() -> endedWhenIdle.inTransaction(connection -> {
            execute(connection, WRITE_PROBE);
            transactions.inTransaction(next -> execute(next, WRITE_PROBE));
        })).isInstanceOf(PostgresStoreException.class);

        assertThat(probes()).isEqualTo(1);
    }

    @Test
    void limitsPausesOnlyDuringWrite() throws SQLException {
        try (Connection connection = database.getConnection()) {
            Transactions.commitOrRollBack(connection, open -> assertThat(pauseLimit(open)).isEqualTo("10s"));

            assertThat(pauseLimit(connection)).isEqualTo("0");
        }
    }

    @Test
    void keepsPauseLimitChosenByUser() {
        Transactions withOwnLimit = new Transactions(
                TestDatabase.migratedWithOptions("-c idle_in_transaction_session_timeout=2min"));

        withOwnLimit.inTransaction(connection -> assertThat(pauseLimit(connection)).isEqualTo("2min"));
    }

    private static String pauseLimit(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery("SHOW idle_in_transaction_session_timeout")) {
            rows.next();
            return rows.getString(1);
        }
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
