package dev.kaantopcu.kasa.postgres;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Objects;

final class Transactions {

    private final DataSource dataSource;

    Transactions(DataSource dataSource) {
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource");
    }

    void inTransaction(SqlWork work) {
        try (Connection connection = dataSource.getConnection()) {
            commitOrRollBack(connection, work);
        } catch (SQLException e) {
            throw new PostgresStoreException("The database could not complete the transaction", e);
        }
    }

    static void commitOrRollBack(Connection connection, SqlWork work) throws SQLException {
        connection.setAutoCommit(false);
        try {
            work.run(connection);
            connection.commit();
        } catch (SQLException | RuntimeException | Error failure) {
            rollBackAfter(connection, failure);
            throw failure;
        }
    }

    private static void rollBackAfter(Connection connection, Throwable failure) {
        try {
            connection.rollback();
        } catch (SQLException rollbackFailure) {
            failure.addSuppressed(rollbackFailure);
        }
    }
}
