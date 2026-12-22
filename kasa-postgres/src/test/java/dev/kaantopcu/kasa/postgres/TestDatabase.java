package dev.kaantopcu.kasa.postgres;

import org.flywaydb.core.Flyway;
import org.postgresql.ds.PGSimpleDataSource;
import org.testcontainers.postgresql.PostgreSQLContainer;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;

final class TestDatabase {

    static final String VERSION = System.getProperty("kasa.postgres.version", "18");

    private static final PostgreSQLContainer POSTGRES = start();
    private static final DataSource MIGRATED = migrate();

    private TestDatabase() {
    }

    static DataSource dataSource() {
        return dataSourceWithPassword(POSTGRES.getPassword());
    }

    static DataSource migratedWithOptions(String options) {
        PGSimpleDataSource dataSource = dataSourceWithPassword(POSTGRES.getPassword());
        dataSource.setOptions(options);
        return dataSource;
    }

    static PGSimpleDataSource dataSourceWithPassword(String password) {
        PGSimpleDataSource dataSource = new PGSimpleDataSource();
        dataSource.setUrl(POSTGRES.getJdbcUrl());
        dataSource.setUser(POSTGRES.getUsername());
        dataSource.setPassword(password);
        return dataSource;
    }

    static DataSource migrated() {
        return MIGRATED;
    }

    static void executeWithoutForeignKeys(String sql) throws SQLException {
        try (Connection connection = MIGRATED.getConnection(); Statement statement = connection.createStatement()) {
            statement.execute("SET session_replication_role = replica");
            statement.execute(sql);
        }
    }

    static DataSource createDatabase(String name) throws SQLException {
        try (Connection connection = dataSource().getConnection(); Statement statement = connection.createStatement()) {
            statement.execute("CREATE DATABASE " + name);
        }
        return dataSource(name, POSTGRES.getUsername(), POSTGRES.getPassword());
    }

    static DataSource dataSource(String database, String user, String password) {
        PGSimpleDataSource dataSource = new PGSimpleDataSource();
        dataSource.setUrl(POSTGRES.getJdbcUrl());
        dataSource.setDatabaseName(database);
        dataSource.setUser(user);
        dataSource.setPassword(password);
        return dataSource;
    }

    static void installKasa(DataSource dataSource) {
        Flyway.configure()
                .dataSource(dataSource)
                .schemas("kasa")
                .locations("classpath:kasa/schema")
                .load()
                .migrate();
    }

    private static DataSource migrate() {
        DataSource dataSource = dataSource();
        installKasa(dataSource);
        return dataSource;
    }

    private static PostgreSQLContainer start() {
        PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:" + VERSION);
        postgres.start();
        return postgres;
    }
}
