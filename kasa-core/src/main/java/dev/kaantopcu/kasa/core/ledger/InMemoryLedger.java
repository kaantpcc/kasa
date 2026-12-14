package dev.kaantopcu.kasa.core.ledger;

import dev.kaantopcu.kasa.core.account.Account;
import dev.kaantopcu.kasa.core.account.AccountId;
import dev.kaantopcu.kasa.core.account.AccountStatus;
import dev.kaantopcu.kasa.core.account.HoldableAccount;
import dev.kaantopcu.kasa.core.money.Money;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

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
 * <p><b>Time:</b> the ledger stamps each transaction with the {@link Clock} it was created with. Pass
 * {@code Clock.systemUTC()} in production and a fixed clock in tests. If the clock moves backwards, the
 * ledger reuses the last recorded time, so recording times never go backwards. A transaction without a
 * value date gets the recording date in the clock's time zone.
 *
 * <p><b>Performance:</b> posting, current balances, active holds and branch balances do not slow down as the
 * ledger grows. Past balances and statements find their period by binary search over the account's entries,
 * then copy only the lines in it. {@link #verifyChain()} and {@link #trialBalance(Instant)} read every
 * transaction.
 */
public final class InMemoryLedger implements Ledger {

    private final LedgerStore store = new LockingLedgerStore();
    private final Clock clock;

    /**
     * Creates an empty ledger.
     *
     * @param clock the clock that stamps recording times and decides default value dates
     */
    public InMemoryLedger(Clock clock) {
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    @Override
    public void open(Account account) {
        Objects.requireNonNull(account, "account");
        store.write(data -> new AccountFlow(data).open(account));
    }

    @Override
    public void openHoldable(HoldableAccount account) {
        Objects.requireNonNull(account, "account");
        store.write(data -> new AccountFlow(data).openHoldable(account));
    }

    @Override
    public void freeze(Account account) {
        Objects.requireNonNull(account, "account");
        store.write(data -> new AccountFlow(data).changeStatus(account, AccountStatus.FROZEN));
    }

    @Override
    public void unfreeze(Account account) {
        Objects.requireNonNull(account, "account");
        store.write(data -> new AccountFlow(data).changeStatus(account, AccountStatus.OPEN));
    }

    @Override
    public void close(Account account) {
        Objects.requireNonNull(account, "account");
        store.write(data -> new AccountFlow(data).close(account));
    }

    @Override
    public void post(Transaction transaction) {
        Objects.requireNonNull(transaction, "transaction");
        transaction.idempotencyKey().requireNotReserved();
        store.write(data -> postingsIn(data).post(transaction));
    }

    @Override
    public void placeHold(Hold hold) {
        Objects.requireNonNull(hold, "hold");
        hold.key().requireNotReserved();
        store.write(data -> holdsIn(data).place(hold));
    }

    @Override
    public void captureHold(IdempotencyKey holdKey, Account destination, Money amount) {
        Objects.requireNonNull(holdKey, "holdKey");
        Objects.requireNonNull(destination, "destination");
        Objects.requireNonNull(amount, "amount");
        store.write(data -> holdsIn(data).capture(holdKey, destination, amount));
    }

    @Override
    public void releaseHold(IdempotencyKey holdKey) {
        Objects.requireNonNull(holdKey, "holdKey");
        store.write(data -> holdsIn(data).release(holdKey));
    }

    @Override
    public void reverse(IdempotencyKey key) {
        Objects.requireNonNull(key, "key");
        key.requireNotReversal();
        store.write(data -> postingsIn(data).reverse(key));
    }

    @Override
    public Money balance(Account account) {
        Objects.requireNonNull(account, "account");
        return store.read(data -> new LedgerQueries(data).balance(account));
    }

    @Override
    public Money balanceAsOf(Account account, Instant asOf) {
        Objects.requireNonNull(account, "account");
        Objects.requireNonNull(asOf, "asOf");
        return store.read(data -> new LedgerQueries(data).balanceAsOf(account, asOf));
    }

    @Override
    public List<Entry> entries(Account account) {
        Objects.requireNonNull(account, "account");
        return store.read(data -> new LedgerQueries(data).entries(account));
    }

    @Override
    public Statement statement(Account account, Instant from, Instant to) {
        Objects.requireNonNull(account, "account");
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        return store.read(data -> new LedgerQueries(data).statement(account, from, to));
    }

    @Override
    public Money totalBalance(HoldableAccount account) {
        Objects.requireNonNull(account, "account");
        return store.read(data -> new LedgerQueries(data).totalBalance(account));
    }

    @Override
    public List<Hold> activeHolds(HoldableAccount account) {
        Objects.requireNonNull(account, "account");
        return store.read(data -> new LedgerQueries(data).activeHolds(account));
    }

    @Override
    public Money balanceUnder(AccountId branch) {
        Objects.requireNonNull(branch, "branch");
        return store.read(data -> new LedgerQueries(data).balanceUnder(branch));
    }

    @Override
    public TrialBalance trialBalance(Instant asOf) {
        Objects.requireNonNull(asOf, "asOf");
        return store.read(data -> new LedgerQueries(data).trialBalance(asOf));
    }

    @Override
    public AccountStatus status(Account account) {
        Objects.requireNonNull(account, "account");
        return store.read(data -> new LedgerQueries(data).status(account));
    }

    @Override
    public Optional<PostedTransaction> posted(IdempotencyKey key) {
        Objects.requireNonNull(key, "key");
        return store.read(data -> data.findPosted(key));
    }

    @Override
    public Optional<IdempotencyKey> verifyChain() {
        return store.read(data -> new LedgerQueries(data).verifyChain());
    }

    private PostingFlow postingsIn(WriteStore data) {
        return new PostingFlow(data, clock);
    }

    private HoldFlow holdsIn(WriteStore data) {
        return new HoldFlow(data, postingsIn(data));
    }
}
