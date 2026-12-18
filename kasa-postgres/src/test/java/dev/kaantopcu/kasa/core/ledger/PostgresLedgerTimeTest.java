package dev.kaantopcu.kasa.core.ledger;

import dev.kaantopcu.kasa.postgres.EmptyLedgerTables;
import org.junit.jupiter.api.extension.ExtendWith;

import java.time.Clock;

@ExtendWith(EmptyLedgerTables.class)
class PostgresLedgerTimeTest extends LedgerTimeContractTest {

    @Override
    protected Ledger createLedger(Clock clock) {
        return new StoreLedger(EmptyLedgerTables.store(), clock);
    }
}
