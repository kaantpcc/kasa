package dev.kaantopcu.kasa.postgres;

import java.sql.Connection;
import java.sql.SQLException;

@FunctionalInterface
interface SqlQuery<T> {

    T run(Connection connection) throws SQLException;
}
