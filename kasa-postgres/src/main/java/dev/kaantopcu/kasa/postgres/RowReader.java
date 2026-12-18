package dev.kaantopcu.kasa.postgres;

import java.sql.ResultSet;
import java.sql.SQLException;

@FunctionalInterface
interface RowReader<T> {

    T read(ResultSet row) throws SQLException;
}
