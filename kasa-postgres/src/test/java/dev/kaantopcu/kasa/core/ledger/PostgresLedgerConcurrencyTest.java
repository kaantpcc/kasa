package dev.kaantopcu.kasa.core.ledger;

import dev.kaantopcu.kasa.postgres.EmptyLedgerTables;
import org.junit.jupiter.api.extension.ExtendWith;

@ExtendWith(EmptyLedgerTables.class)
class PostgresLedgerConcurrencyTest extends LedgerConcurrencyContractTest {

    @Override
    protected Ledger createLedger() {
        return new StoreLedger(EmptyLedgerTables.store(), TestClocks.FIXED);
    }

    @Override
    protected int orderCount() {
        return 500;
    }

    @Override
    protected int holdRequestCount() {
        return 100;
    }
}
