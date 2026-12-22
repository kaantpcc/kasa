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
 * A {@link Ledger} that keeps its data in a {@link LedgerStore}, such as a database.
 *
 * <p>To keep everything in memory, use {@link InMemoryLedger}. This class is for other kinds of storage: the
 * ledger checks every rule itself and asks the store only to load and save data, so it behaves the same with
 * every store that follows the contract of {@link LedgerStore}.
 *
 * <p><b>Thread safety:</b> an instance is safe to share between threads if its store follows the contract of
 * {@link LedgerStore}. Every returned object is immutable.
 *
 * <p><b>Time:</b> the ledger stamps each transaction with the {@link Clock} it was created with. Pass
 * {@code Clock.systemUTC()} in production and a fixed clock in tests. If the clock moves backwards, the
 * ledger reuses the last recorded time, so recording times never go backwards. Recording times keep only
 * microseconds. A transaction without a value date gets the recording date in the clock's time zone.
 *
 * <p>This class may change before version 1.0.
 */
public sealed class StoreLedger implements Ledger permits InMemoryLedger {

    private final LedgerStore store;
    private final Clock clock;

    /**
     * Creates a ledger that keeps its data in a store.
     *
     * @param store the store that keeps the data
     * @param clock the clock that stamps recording times and decides default value dates
     */
    public StoreLedger(LedgerStore store, Clock clock) {
        this.store = Objects.requireNonNull(store, "store");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    @Override
    public void open(Account account) {
        Objects.requireNonNull(account, "account");
        store.write(data -> accountsIn(data).open(account));
    }

    @Override
    public void openHoldable(HoldableAccount account) {
        Objects.requireNonNull(account, "account");
        store.write(data -> accountsIn(data).openHoldable(account));
    }

    @Override
    public void freeze(Account account) {
        Objects.requireNonNull(account, "account");
        store.write(data -> accountsIn(data).changeStatus(account, AccountStatus.FROZEN));
    }

    @Override
    public void unfreeze(Account account) {
        Objects.requireNonNull(account, "account");
        store.write(data -> accountsIn(data).changeStatus(account, AccountStatus.OPEN));
    }

    @Override
    public void close(Account account) {
        Objects.requireNonNull(account, "account");
        store.write(data -> accountsIn(data).close(account));
    }

    @Override
    public void post(Transaction transaction) {
        Objects.requireNonNull(transaction, "transaction");
        transaction.idempotencyKey().requireValidForNewRecord();
        store.write(data -> postingsIn(data).post(transaction));
    }

    @Override
    public void placeHold(Hold hold) {
        Objects.requireNonNull(hold, "hold");
        hold.key().requireValidForNewRecord();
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
    public Optional<BrokenRecord> verifyChain() {
        return store.read(data -> new LedgerQueries(data).verifyChain());
    }

    private AccountFlow accountsIn(WriteStore data) {
        return new AccountFlow(data, clock);
    }

    private PostingFlow postingsIn(WriteStore data) {
        return new PostingFlow(data, clock);
    }

    private HoldFlow holdsIn(WriteStore data) {
        return new HoldFlow(data, postingsIn(data), accountsIn(data));
    }
}
