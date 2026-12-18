package dev.kaantopcu.kasa.postgres;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SqlTest {

    @Test
    void closesStatementWhenValueCannotBeBound() throws SQLException {
        List<PreparedStatement> prepared = new ArrayList<>();
        try (Connection connection = TestDatabase.migrated().getConnection()) {
            Sql sql = new Sql(recordingStatements(connection, prepared));

            assertThatThrownBy(() -> sql.update("SELECT ?", new Object()))
                    .isInstanceOf(PostgresStoreException.class);

            assertThat(prepared).hasSize(1);
            assertThat(prepared.getFirst().isClosed()).isTrue();
        }
    }

    @Test
    void reportsFailedQueryAsStoreFailure() throws SQLException {
        try (Connection connection = TestDatabase.migrated().getConnection()) {
            Sql sql = new Sql(connection);

            assertThatThrownBy(() -> sql.queryForList("SELECT * FROM kasa.missing", row -> row.getString(1)))
                    .isInstanceOf(PostgresStoreException.class)
                    .cause()
                    .isInstanceOfSatisfying(SQLException.class, e -> assertThat(e.getSQLState()).isEqualTo("42P01"));
        }
    }

    private static Connection recordingStatements(Connection connection, List<PreparedStatement> prepared) {
        return (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(), new Class<?>[] {Connection.class},
                (proxy, method, arguments) -> {
                    Object result = method.invoke(connection, arguments);
                    if (result instanceof PreparedStatement statement) {
                        prepared.add(statement);
                    }
                    return result;
                });
    }
}
