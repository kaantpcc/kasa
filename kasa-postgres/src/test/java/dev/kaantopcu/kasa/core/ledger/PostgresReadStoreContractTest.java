package dev.kaantopcu.kasa.core.ledger;

import dev.kaantopcu.kasa.postgres.TestLedgerDatabase;
import org.junit.jupiter.api.AfterEach;

class PostgresReadStoreContractTest extends ReadStoreContractTest {

    @Override
    protected LedgerStore createStore() {
        return TestLedgerDatabase.emptyLedgerStore();
    }

    @AfterEach
    void emptyTables() {
        TestLedgerDatabase.empty();
    }
}
