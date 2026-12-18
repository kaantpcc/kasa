package dev.kaantopcu.kasa.core.ledger;

import dev.kaantopcu.kasa.postgres.TestTransactions;
import org.junit.jupiter.api.AfterEach;

import java.sql.SQLException;

class PostgresWriteStoreContractTest extends WriteStoreContractTest {

    private final TestTransactions transactions = new TestTransactions();

    @Override
    protected WriteStore createStore() {
        return transactions.newWriteStore();
    }

    @AfterEach
    void rollBack() throws SQLException {
        transactions.rollBackAll();
    }
}
