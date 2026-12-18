package dev.kaantopcu.kasa.postgres;

import dev.kaantopcu.kasa.core.account.Account;
import dev.kaantopcu.kasa.core.ledger.AccountOpened;
import dev.kaantopcu.kasa.core.ledger.Hash;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.util.Currency;

import static dev.kaantopcu.kasa.postgres.SchemaFixture.hashAt;

abstract class WriteStoreTestCase {

    static final Currency TRY = Currency.getInstance("TRY");
    static final Instant RECORDED_AT = Instant.parse("2026-12-18T10:15:30.123456Z");

    Connection connection;
    PostgresWriteStore store;

    @BeforeEach
    void startTransaction() throws SQLException {
        connection = TestDatabase.migrated().getConnection();
        connection.setAutoCommit(false);
        store = new PostgresWriteStore(connection);
    }

    @AfterEach
    void rollBack() throws SQLException {
        connection.rollback();
        connection.close();
    }

    static AccountOpened opening(Account account, long position) {
        return new AccountOpened(account, RECORDED_AT, hash(position - 1), hash(position));
    }

    static Hash hash(long position) {
        return new Hash(hashAt(position));
    }
}
