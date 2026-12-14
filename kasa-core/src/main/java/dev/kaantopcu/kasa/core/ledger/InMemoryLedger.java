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
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.function.Function;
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
        write(() -> openAccount(account));
    }

    @Override
    public void openHoldable(HoldableAccount account) {
        Objects.requireNonNull(account, "account");
        write(() -> openHoldableAccount(account));
    }

    @Override
    public void freeze(Account account) {
        Objects.requireNonNull(account, "account");
        write(() -> changeStatus(account, AccountStatus.FROZEN));
    }

    @Override
    public void unfreeze(Account account) {
        Objects.requireNonNull(account, "account");
        write(() -> changeStatus(account, AccountStatus.OPEN));
    }

    @Override
    public void close(Account account) {
        Objects.requireNonNull(account, "account");
        write(() -> closeAccount(account));
    }

    @Override
    public void post(Transaction transaction) {
        Objects.requireNonNull(transaction, "transaction");
        transaction.idempotencyKey().requireNotReserved();
        write(() -> recordOutsideHolds(transaction));
    }

    @Override
    public void placeHold(Hold hold) {
        Objects.requireNonNull(hold, "hold");
        hold.key().requireNotReserved();
        write(() -> recordHold(hold));
    }

    @Override
    public void captureHold(IdempotencyKey holdKey, Account destination, Money amount) {
        Objects.requireNonNull(holdKey, "holdKey");
        Objects.requireNonNull(destination, "destination");
        Objects.requireNonNull(amount, "amount");
        write(() -> recordCapture(holdKey, destination, amount));
    }

    @Override
    public void releaseHold(IdempotencyKey holdKey) {
        Objects.requireNonNull(holdKey, "holdKey");
        write(() -> settleHold(holdKey, Hold::release));
    }

    @Override
    public void reverse(IdempotencyKey key) {
        Objects.requireNonNull(key, "key");
        key.requireNotReversal();
        write(() -> recordReversal(key));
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

    private void openAccount(Account account) {
        requireOpenable(account);
        accounts.open(account);
    }

    private void openHoldableAccount(HoldableAccount account) {
        requireEmptyWhenFirstHeld(account.held());
        requireOpenable(account.available());
        requireOpenable(account.held());
        accounts.open(account.available());
        accounts.open(account.held());
        accounts.markHeld(account.held().id());
    }

    private void requireOpenable(Account account) {
        findState(account.id()).ifPresent(opened -> AccountRules.requireOpenableAgain(opened, account));
    }

    private void requireEmptyWhenFirstHeld(Account held) {
        findState(held.id()).ifPresent(opened -> HoldRules.requireEmptyWhenFirstHeld(opened, held));
    }

    private void changeStatus(Account account, AccountStatus target) {
        AccountState opened = openedStateOf(account);
        if (opened.status() == target) {
            return;
        }
        AccountRules.requireNotClosed(opened);
        accounts.changeStatus(account.id(), target);
    }

    private void closeAccount(Account account) {
        AccountState opened = openedStateOf(account);
        if (opened.status() == AccountStatus.CLOSED) {
            return;
        }
        AccountRules.requireClosable(opened, holds.activeCountFrom(account.id()));
        accounts.changeStatus(account.id(), AccountStatus.CLOSED);
    }

    private void recordOutsideHolds(Transaction transaction) {
        Posting posting = load(transaction);
        HoldRules.requireOutsideHolds(posting);
        record(posting);
    }

    private void recordReversal(IdempotencyKey key) {
        PostedTransaction original = journal.postedWith(key)
                .orElseThrow(() -> new TransactionNotFoundException(key));
        recordOutsideHolds(original.transaction().reversedOn(original.valueDate()));
    }

    private void recordHold(Hold hold) {
        requireEmptyWhenFirstHeld(hold.account().held());
        record(load(hold.place()));
        holds.remember(hold);
        accounts.markHeld(hold.account().held().id());
    }

    private void recordCapture(IdempotencyKey holdKey, Account destination, Money amount) {
        findState(destination.id()).ifPresent(HoldRules::requireNotHeld);
        settleHold(holdKey, hold -> hold.capture(destination, amount));
    }

    private void settleHold(IdempotencyKey holdKey, Function<Hold, Transaction> settlement) {
        HoldState state = holds.find(holdKey).orElseThrow(() -> new TransactionNotFoundException(holdKey));
        Transaction settlementTransaction = settlement.apply(state.hold());
        Optional<PostedTransaction> existing = journal.postedWith(settlementTransaction.idempotencyKey());
        if (existing.isPresent() && existing.get().transaction().equals(settlementTransaction)) {
            return;
        }
        HoldRules.requireUnsettled(state);
        record(load(settlementTransaction));
        holds.settle(state.hold());
    }

    private void record(Posting posting) {
        Transaction transaction = posting.transaction();
        Optional<PostedTransaction> existing = journal.postedWith(transaction.idempotencyKey());
        if (existing.isPresent()) {
            existing.get().requireRepeatedBy(transaction);
            return;
        }
        PostingRules.check(posting);
        journal.append(stamp(transaction));
    }

    private Posting load(Transaction transaction) {
        Map<AccountId, AccountState> states = new HashMap<>();
        for (Entry entry : transaction.entries()) {
            findState(entry.account().id()).ifPresent(opened -> states.put(opened.account().id(), opened));
        }
        return new Posting(transaction, states, transaction.refundOf().flatMap(this::refundLimitsOf));
    }

    private Optional<RefundLimits> refundLimitsOf(IdempotencyKey originalKey) {
        return journal.postedWith(originalKey)
                .map(original -> new RefundLimits(original.transaction(), journal.refundChainOf(originalKey)));
    }

    private Optional<AccountState> findState(AccountId id) {
        return accounts.find(id).map(this::stateOf);
    }

    private AccountState openedStateOf(Account account) {
        requireOpened(account);
        return stateOf(account);
    }

    private AccountState stateOf(Account opened) {
        AccountId id = opened.id();
        return new AccountState(opened, accounts.statusOf(id), accounts.isHeld(id), journal.balanceOf(opened));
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

    private PostedTransaction stamp(Transaction transaction) {
        Instant recordedAt = nextRecordedAt();
        LocalDate valueDate = transaction.valueDate().orElse(LocalDate.ofInstant(recordedAt, clock.getZone()));
        Hash previousHash = journal.latestHash();
        Hash hash = HashChain.hashOf(previousHash, HashChain.canonicalOf(transaction, recordedAt, valueDate));
        return new PostedTransaction(transaction, recordedAt, valueDate, previousHash, hash);
    }

    private Instant nextRecordedAt() {
        Instant now = clock.instant();
        Optional<Instant> latest = journal.latestRecordedAt();
        if (latest.isPresent() && now.isBefore(latest.get())) {
            return latest.get();
        }
        return now;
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

    private void write(Runnable action) {
        lock.writeLock().lock();
        try {
            action.run();
        } finally {
            lock.writeLock().unlock();
        }
    }
}
