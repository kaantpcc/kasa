package dev.kaantopcu.kasa.postgres;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Objects;

final class Transactions {

    private static final String READ_ONLY_SNAPSHOT = "SET TRANSACTION ISOLATION LEVEL REPEATABLE READ, READ ONLY";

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
            work.run(open);
            return null;
        });
    }

    static <T> T readOnly(Connection connection, SqlQuery<T> query) throws SQLException {
        return inTransactionOn(connection, open -> {
            try (Statement statement = open.createStatement()) {
                statement.execute(READ_ONLY_SNAPSHOT);
            }
            return query.run(open);
        });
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
