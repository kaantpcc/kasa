package dev.kaantopcu.kasa.core.ledger;

import dev.kaantopcu.kasa.postgres.EmptyLedgerTables;
import org.junit.jupiter.api.extension.ExtendWith;

import java.time.Clock;

@ExtendWith(EmptyLedgerTables.class)
class PostgresLedgerPropertyTest extends LedgerPropertyContractTest {

    private static final String SEED_COUNT_PROPERTY = "kasa.property.seeds";
    private static final long EVERY_BUILD_SEED_COUNT = 3;
    private static final long SEED_COUNT = Long.getLong(SEED_COUNT_PROPERTY, EVERY_BUILD_SEED_COUNT);

    @Override
    protected Ledger createLedger(Clock clock) {
        return new StoreLedger(EmptyLedgerTables.store(), clock);
    }

    @Override
    protected long seedCount() {
        return SEED_COUNT;
    }
}
