package dev.kaantopcu.kasa.core.ledger;

import java.time.Clock;
import java.time.Instant;

/**
 * A {@link Ledger} that keeps everything in memory.
 *
 * <p>Use it in tests, prototypes, or applications that rebuild their state on start-up; everything is lost
 * when the process stops.
 *
 * <p><b>Thread safety:</b> an instance is safe to share between threads. Writes run one at a time, and
 * reads run in parallel with each other but never during a write, so a reader never sees half of a
 * transaction. Every returned object is immutable.
 *
 * <p><b>Time:</b> recording times and value dates work as described in {@link StoreLedger}.
 *
 * <p><b>Performance:</b> posting, current balances, active holds and branch balances do not slow down as the
 * ledger grows. Past balances and statements find their period by binary search over the account's entries,
 * then copy only the lines in it. {@link #verifyChain()} and {@link #trialBalance(Instant)} read every
 * transaction.
 */
public final class InMemoryLedger extends StoreLedger {

    /**
     * Creates an empty ledger.
     *
     * @param clock the clock that stamps recording times and decides default value dates
     */
    public InMemoryLedger(Clock clock) {
        super(new LockingLedgerStore(), clock);
    }
}
