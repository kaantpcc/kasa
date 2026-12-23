package dev.kaantopcu.kasa.postgres;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Objects;

final class Transactions {

    private static final String READ_ONLY_SNAPSHOT = "SET TRANSACTION ISOLATION LEVEL REPEATABLE READ, READ ONLY";
    private static final long WRITE_LOCK_KEY = 0x6B6173615F6C6564L;
    // An application that hangs in the middle of a write would keep its turn, and all other writes would wait forever.
    private static final String LIMIT_PAUSES = "SELECT set_config('idle_in_transaction_session_timeout', '10s', true) "
            + "WHERE current_setting('idle_in_transaction_session_timeout') = '0'; ";
    // REPEATABLE READ would fix what the write sees before it waits, and it would miss the writes it waited for.
    private static final String WAIT_FOR_TURN = "SET TRANSACTION ISOLATION LEVEL READ COMMITTED; "
            + LIMIT_PAUSES
            + "SELECT pg_advisory_xact_lock(" + WRITE_LOCK_KEY + ")";

    private final DataSource dataSource;

    Transactions(DataSource dataSource) {
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource");
    }

    void inTransaction(SqlWork work) {
        onConnection(connection -> {
            commitOrRollBack(connection, work);
            return null;
        });
    }

    <T> T inReadOnlyTransaction(SqlQuery<T> query) {
        return onConnection(connection -> readOnly(connection, query));
    }

    static void commitOrRollBack(Connection connection, SqlWork work) throws SQLException {
        inTransactionOn(connection, open -> {
            execute(open, WAIT_FOR_TURN);
            work.run(open);
            return null;
        });
    }

    static <T> T readOnly(Connection connection, SqlQuery<T> query) throws SQLException {
        return inTransactionOn(connection, open -> {
            execute(open, READ_ONLY_SNAPSHOT);
            return query.run(open);
        });
    }

    private static void execute(Connection connection, String sql) throws SQLException {
        try (Statement statement = connection.createStatement()) {
            statement.execute(sql);
        }
    }

    private <T> T onConnection(SqlQuery<T> use) {
        try (Connection connection = dataSource.getConnection()) {
            return use.run(connection);
        } catch (SQLException e) {
            throw new PostgresStoreException("The database could not complete the transaction", e);
        }
    }

    private static <T> T inTransactionOn(Connection connection, SqlQuery<T> work) throws SQLException {
        boolean autoCommit = connection.getAutoCommit();
        connection.setAutoCommit(false);
        try {
            T result = work.run(connection);
            connection.commit();
            connection.setAutoCommit(autoCommit);
            return result;
        } catch (SQLException | RuntimeException | Error failure) {
            endAfter(connection, failure, autoCommit);
            throw failure;
        }
    }

    private static void endAfter(Connection connection, Throwable failure, boolean autoCommit) {
        try {
            connection.rollback();
            connection.setAutoCommit(autoCommit);
        } catch (SQLException cleanupFailure) {
            failure.addSuppressed(cleanupFailure);
        }
    }
}
