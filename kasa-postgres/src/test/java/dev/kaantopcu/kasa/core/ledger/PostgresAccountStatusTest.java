package dev.kaantopcu.kasa.core.ledger;

import dev.kaantopcu.kasa.postgres.EmptyLedgerTables;
import org.junit.jupiter.api.extension.ExtendWith;

@ExtendWith(EmptyLedgerTables.class)
class PostgresAccountStatusTest extends AccountStatusContractTest {

    @Override
    protected Ledger createLedger() {
        return new StoreLedger(EmptyLedgerTables.store(), TestClocks.FIXED);
    }
}
