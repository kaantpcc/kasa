package dev.kaantopcu.kasa.postgres;

import dev.kaantopcu.kasa.core.ledger.WriteStore;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

public final class TestTransactions {

    private final List<Connection> connections = new ArrayList<>();

    public WriteStore newWriteStore() {
        try {
            return new PostgresWriteStore(begin());
        } catch (SQLException e) {
            throw new IllegalStateException("Could not start a test transaction", e);
        }
    }

    public void rollBackAll() throws SQLException {
        for (Connection connection : connections) {
            connection.rollback();
            connection.close();
        }
        connections.clear();
    }

    Connection begin() throws SQLException {
        Connection connection = TestDatabase.migrated().getConnection();
        connections.add(connection);
        connection.setAutoCommit(false);
        return connection;
    }
}
