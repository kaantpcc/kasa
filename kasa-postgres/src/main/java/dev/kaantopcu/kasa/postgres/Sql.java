package dev.kaantopcu.kasa.postgres;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

final class Sql {

    private static final String UNDEFINED_TABLE = "42P01";
    private static final Instant EARLIEST_STORABLE_TIME = Instant.parse("-4712-01-01T00:00:00Z");
    private static final Instant LATEST_STORABLE_TIME = Instant.parse("+294276-12-31T23:59:59.999999Z");

    private final Connection connection;

    Sql(Connection connection) {
        this.connection = Objects.requireNonNull(connection, "connection");
    }

    void update(String statement, Object... values) {
        try (PreparedStatement prepared = connection.prepareStatement(statement)) {
            bind(prepared, values);
            prepared.executeUpdate();
        } catch (SQLException e) {
            throw rejected(e);
        }
    }

    void updateAll(String statement, List<Object[]> rows) {
        try (PreparedStatement prepared = connection.prepareStatement(statement)) {
            for (Object[] values : rows) {
                bind(prepared, values);
                prepared.addBatch();
            }
            prepared.executeBatch();
        } catch (SQLException e) {
            throw rejected(e);
        }
    }

    <T> Optional<T> queryForOne(String query, RowReader<T> reader, Object... values) {
        return queryForList(query, reader, values).stream().findFirst();
    }

    <T> List<T> queryForList(String query, RowReader<T> reader, Object... values) {
        try (PreparedStatement prepared = connection.prepareStatement(query)) {
            bind(prepared, values);
            return readAll(prepared, reader);
        } catch (SQLException e) {
            throw rejected(e);
        }
    }

    static OffsetDateTime timeBound(Instant instant) {
        if (instant.isBefore(EARLIEST_STORABLE_TIME)) {
            return OffsetDateTime.MIN;
        }
        if (instant.isAfter(LATEST_STORABLE_TIME)) {
            return OffsetDateTime.MAX;
        }
        Instant wholeMicros = instant.truncatedTo(ChronoUnit.MICROS);
        Instant roundedUp = wholeMicros.equals(instant) ? instant : wholeMicros.plus(1, ChronoUnit.MICROS);
        return OffsetDateTime.ofInstant(roundedUp, ZoneOffset.UTC);
    }

    static Instant instantOf(ResultSet row, String column) throws SQLException {
        return row.getObject(column, OffsetDateTime.class).toInstant();
    }

    private static void bind(PreparedStatement prepared, Object... values) throws SQLException {
        for (int i = 0; i < values.length; i++) {
            prepared.setObject(i + 1, toSqlValue(values[i]));
        }
    }

    private static <T> List<T> readAll(PreparedStatement prepared, RowReader<T> reader) throws SQLException {
        try (ResultSet rows = prepared.executeQuery()) {
            List<T> results = new ArrayList<>();
            while (rows.next()) {
                results.add(reader.read(rows));
            }
            return Collections.unmodifiableList(results);
        }
    }

    private static Object toSqlValue(Object value) {
        return value instanceof Instant instant ? OffsetDateTime.ofInstant(instant, ZoneOffset.UTC) : value;
    }

    private static PostgresStoreException rejected(SQLException cause) {
        String message = UNDEFINED_TABLE.equals(cause.getSQLState())
                ? "A kasa table is missing. Run the SQL scripts from kasa/schema in the kasa-postgres jar first"
                : "The database rejected a statement";
        return new PostgresStoreException(message, cause);
    }
}
