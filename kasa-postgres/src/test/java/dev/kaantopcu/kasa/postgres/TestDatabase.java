package dev.kaantopcu.kasa.postgres;

import org.postgresql.ds.PGSimpleDataSource;
import org.testcontainers.postgresql.PostgreSQLContainer;

import javax.sql.DataSource;

final class TestDatabase {

    static final String VERSION = System.getProperty("kasa.postgres.version", "18");

    private static final PostgreSQLContainer POSTGRES = start();

    private TestDatabase() {
    }

    static DataSource dataSource() {
        PGSimpleDataSource dataSource = new PGSimpleDataSource();
        dataSource.setUrl(POSTGRES.getJdbcUrl());
        dataSource.setUser(POSTGRES.getUsername());
        dataSource.setPassword(POSTGRES.getPassword());
        return dataSource;
    }

    private static PostgreSQLContainer start() {
        PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:" + VERSION);
        postgres.start();
        return postgres;
    }
}
