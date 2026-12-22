package dev.kaantopcu.kasa.postgres;

import org.flywaydb.core.Flyway;
import org.postgresql.ds.PGSimpleDataSource;
import org.testcontainers.postgresql.PostgreSQLContainer;

import javax.sql.DataSource;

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

    private static DataSource migrate() {
        DataSource dataSource = dataSource();
        Flyway.configure()
                .dataSource(dataSource)
                .schemas("kasa")
                .locations("classpath:db/migration/kasa")
                .load()
                .migrate();
        return dataSource;
    }

    private static PostgreSQLContainer start() {
        PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:" + VERSION);
        postgres.start();
        return postgres;
    }
}
