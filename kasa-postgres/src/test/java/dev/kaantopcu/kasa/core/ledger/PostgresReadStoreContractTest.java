package dev.kaantopcu.kasa.core.ledger;

import dev.kaantopcu.kasa.postgres.EmptyLedgerTables;
import org.junit.jupiter.api.extension.ExtendWith;

@ExtendWith(EmptyLedgerTables.class)
class PostgresReadStoreContractTest extends ReadStoreContractTest {

    @Override
    protected LedgerStore createStore() {
        return EmptyLedgerTables.store();
    }
}
