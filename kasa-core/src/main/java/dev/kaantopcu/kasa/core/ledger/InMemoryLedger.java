package dev.kaantopcu.kasa.core.ledger;

import dev.kaantopcu.kasa.core.account.Account;
import dev.kaantopcu.kasa.core.account.AccountId;
import dev.kaantopcu.kasa.core.account.AccountStatus;
import dev.kaantopcu.kasa.core.account.HoldableAccount;
import dev.kaantopcu.kasa.core.account.Side;
import dev.kaantopcu.kasa.core.money.CurrencyMismatchException;
import dev.kaantopcu.kasa.core.money.Money;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.function.Consumer;
import java.util.function.Supplier;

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

    private final AccountRegistry accounts = new AccountRegistry();
    private final Journal journal = new Journal();
    private final HoldBook holds = new HoldBook();
    private final WriteStore writeStore = new InMemoryWriteStore(accounts, journal, holds);
    private final ReentrantReadWriteLock lock = new ReentrantReadWriteLock();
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
        write(store -> new AccountFlow(store).open(account));
    }

    @Override
    public void openHoldable(HoldableAccount account) {
        Objects.requireNonNull(account, "account");
        write(store -> new AccountFlow(store).openHoldable(account));
    }

    @Override
    public void freeze(Account account) {
        Objects.requireNonNull(account, "account");
        write(store -> new AccountFlow(store).changeStatus(account, AccountStatus.FROZEN));
    }

    @Override
    public void unfreeze(Account account) {
        Objects.requireNonNull(account, "account");
        write(store -> new AccountFlow(store).changeStatus(account, AccountStatus.OPEN));
    }

    @Override
    public void close(Account account) {
        Objects.requireNonNull(account, "account");
        write(store -> new AccountFlow(store).close(account));
    }

    @Override
    public void post(Transaction transaction) {
        Objects.requireNonNull(transaction, "transaction");
        transaction.idempotencyKey().requireNotReserved();
        write(store -> postingsIn(store).post(transaction));
    }

    @Override
    public void placeHold(Hold hold) {
        Objects.requireNonNull(hold, "hold");
        hold.key().requireNotReserved();
        write(store -> holdsIn(store).place(hold));
    }

    @Override
    public void captureHold(IdempotencyKey holdKey, Account destination, Money amount) {
        Objects.requireNonNull(holdKey, "holdKey");
        Objects.requireNonNull(destination, "destination");
        Objects.requireNonNull(amount, "amount");
        write(store -> holdsIn(store).capture(holdKey, destination, amount));
    }

    @Override
    public void releaseHold(IdempotencyKey holdKey) {
        Objects.requireNonNull(holdKey, "holdKey");
        write(store -> holdsIn(store).release(holdKey));
    }

    @Override
    public void reverse(IdempotencyKey key) {
        Objects.requireNonNull(key, "key");
        key.requireNotReversal();
        write(store -> postingsIn(store).reverse(key));
    }

    @Override
    public Money balance(Account account) {
        Objects.requireNonNull(account, "account");
        return read(() -> calculateBalance(account));
    }

    @Override
    public Money balanceAsOf(Account account, Instant asOf) {
        Objects.requireNonNull(account, "account");
        Objects.requireNonNull(asOf, "asOf");
        return read(() -> calculateBalanceAsOf(account, asOf));
    }

    @Override
    public List<Entry> entries(Account account) {
        Objects.requireNonNull(account, "account");
        return read(() -> entriesOf(account));
    }

    @Override
    public Statement statement(Account account, Instant from, Instant to) {
        Objects.requireNonNull(account, "account");
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        return read(() -> buildStatement(account, from, to));
    }

    @Override
    public Money totalBalance(HoldableAccount account) {
        Objects.requireNonNull(account, "account");
        return read(() -> calculateBalance(account.available()).add(calculateBalance(account.held())));
    }

    @Override
    public List<Hold> activeHolds(HoldableAccount account) {
        Objects.requireNonNull(account, "account");
        return read(() -> activeHoldsOn(account));
    }

    @Override
    public Money balanceUnder(AccountId branch) {
        Objects.requireNonNull(branch, "branch");
        return read(() -> calculateBranchBalance(branch));
    }

    @Override
    public TrialBalance trialBalance(Instant asOf) {
        Objects.requireNonNull(asOf, "asOf");
        return read(() -> buildTrialBalance(asOf));
    }

    @Override
    public AccountStatus status(Account account) {
        Objects.requireNonNull(account, "account");
        return read(() -> statusOf(account));
    }

    @Override
    public Optional<PostedTransaction> posted(IdempotencyKey key) {
        Objects.requireNonNull(key, "key");
        return read(() -> journal.postedWith(key));
    }

    @Override
    public Optional<IdempotencyKey> verifyChain() {
        return read(() -> HashChain.firstBrokenLink(journal.postedInOrder()));
    }

    private PostingFlow postingsIn(WriteStore store) {
        return new PostingFlow(store, clock);
    }

    private HoldFlow holdsIn(WriteStore store) {
        return new HoldFlow(store, postingsIn(store));
    }

    private void requireOpened(Account account) {
        Account opened = accounts.find(account.id())
                .orElseThrow(() -> new AccountNotOpenException(account.id()));
        AccountRules.requireSameDefinition(opened, account);
    }

    private List<Hold> activeHoldsOn(HoldableAccount account) {
        requireOpened(account.available());
        return holds.activeOn(account);
    }

    private AccountStatus statusOf(Account account) {
        requireOpened(account);
        return accounts.statusOf(account.id());
    }

    private Money calculateBalance(Account account) {
        requireOpened(account);
        return journal.balanceOf(account);
    }

    private Money calculateBalanceAsOf(Account account, Instant asOf) {
        requireOpened(account);
        return journal.balanceBefore(account, asOf);
    }

    private List<Entry> entriesOf(Account account) {
        requireOpened(account);
        return journal.entriesOf(account);
    }

    private Statement buildStatement(Account account, Instant from, Instant to) {
        requireOpened(account);
        requireOrderedPeriod(from, to);
        Money openingBalance = journal.balanceBefore(account, from);
        List<StatementLine> lines = journal.statementLines(account, from, to);
        Money closingBalance = lines.isEmpty() ? openingBalance : lines.getLast().balanceAfter();
        return new Statement(openingBalance, lines, closingBalance);
    }

    private static void requireOrderedPeriod(Instant from, Instant to) {
        if (from.isAfter(to)) {
            throw new IllegalArgumentException("Statement period must not end before it starts, got %s to %s"
                    .formatted(from, to));
        }
    }

    private Money calculateBranchBalance(AccountId branch) {
        List<Account> branchAccounts = accounts.accountsWithin(branch);
        requireSummable(branch, branchAccounts);
        Money total = Money.zero(branchAccounts.getFirst().currency());
        for (Account account : branchAccounts) {
            total = total.add(calculateBalance(account));
        }
        return total;
    }

    private TrialBalance buildTrialBalance(Instant asOf) {
        List<TrialBalanceLine> lines = new ArrayList<>();
        for (Account account : accounts.opened()) {
            lines.add(trialBalanceLine(account, asOf));
        }
        return new TrialBalance(lines);
    }

    private TrialBalanceLine trialBalanceLine(Account account, Instant asOf) {
        List<Entry> entries = journal.entriesBefore(account, asOf);
        return new TrialBalanceLine(account, totalOn(account, entries, Side.DEBIT), totalOn(account, entries, Side.CREDIT));
    }

    private static Money totalOn(Account account, List<Entry> entries, Side side) {
        Money total = Money.zero(account.currency());
        for (Entry entry : entries) {
            if (entry.side() == side) {
                total = total.add(entry.amount());
            }
        }
        return total;
    }

    private static void requireSummable(AccountId branch, List<Account> branchAccounts) {
        Account first = branchAccounts.getFirst();
        for (Account account : branchAccounts) {
            if (!account.currency().equals(first.currency())) {
                throw new CurrencyMismatchException(first.currency(), account.currency());
            }
            if (account.normalBalance() != first.normalBalance()) {
                throw new MixedNormalBalanceException(branch);
            }
        }
    }

    private <T> T read(Supplier<T> action) {
        lock.readLock().lock();
        try {
            return action.get();
        } finally {
            lock.readLock().unlock();
        }
    }

    private void write(Consumer<WriteStore> change) {
        lock.writeLock().lock();
        try {
            change.accept(writeStore);
        } finally {
            lock.writeLock().unlock();
        }
    }
}
