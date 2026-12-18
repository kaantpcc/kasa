package dev.kaantopcu.kasa.postgres;

import java.sql.Connection;
import java.sql.SQLException;

@FunctionalInterface
interface SqlWork {

    void run(Connection connection) throws SQLException;
}
