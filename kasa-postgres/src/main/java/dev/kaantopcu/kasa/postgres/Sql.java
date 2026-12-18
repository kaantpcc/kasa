package dev.kaantopcu.kasa.postgres;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

final class Sql {

    private final Connection connection;

    Sql(Connection connection) {
        this.connection = Objects.requireNonNull(connection, "connection");
    }

    void update(String statement, Object... values) {
        try (PreparedStatement prepared = prepare(statement, values)) {
            prepared.executeUpdate();
        } catch (SQLException e) {
            throw rejected(e);
        }
    }

    <T> Optional<T> queryForOne(String query, RowReader<T> reader, Object... values) {
        try (PreparedStatement prepared = prepare(query, values);
             ResultSet rows = prepared.executeQuery()) {
            return rows.next() ? Optional.of(reader.read(rows)) : Optional.empty();
        } catch (SQLException e) {
            throw rejected(e);
        }
    }

    <T> List<T> queryForList(String query, RowReader<T> reader, Object... values) {
        try (PreparedStatement prepared = prepare(query, values);
             ResultSet rows = prepared.executeQuery()) {
            List<T> results = new ArrayList<>();
            while (rows.next()) {
                results.add(reader.read(rows));
            }
            return results;
        } catch (SQLException e) {
            throw rejected(e);
        }
    }

    static Instant instantOf(ResultSet row, String column) throws SQLException {
        return row.getObject(column, OffsetDateTime.class).toInstant();
    }

    private PreparedStatement prepare(String sql, Object... values) throws SQLException {
        PreparedStatement prepared = connection.prepareStatement(sql);
        for (int i = 0; i < values.length; i++) {
            prepared.setObject(i + 1, toSqlValue(values[i]));
        }
        return prepared;
    }

    private static Object toSqlValue(Object value) {
        return value instanceof Instant instant ? OffsetDateTime.ofInstant(instant, ZoneOffset.UTC) : value;
    }

    private static PostgresStoreException rejected(SQLException cause) {
        return new PostgresStoreException("The database rejected a statement", cause);
    }
}
