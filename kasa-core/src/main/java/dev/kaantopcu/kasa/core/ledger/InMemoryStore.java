package dev.kaantopcu.kasa.core.ledger;

import dev.kaantopcu.kasa.core.account.Account;
import dev.kaantopcu.kasa.core.account.AccountId;
import dev.kaantopcu.kasa.core.account.HoldableAccount;
import dev.kaantopcu.kasa.core.money.Money;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

// Not thread-safe on its own: LockingLedgerStore guards it with its read or write lock.
final class InMemoryStore implements ReadStore, WriteStore {

    private final AccountRegistry accounts = new AccountRegistry();
    private final Journal journal = new Journal();
    private final HoldBook holds = new HoldBook();
    private final ChainLog chainLog = new ChainLog();

    @Override
    public Optional<AccountState> findAccount(AccountId id) {
        return accounts.find(id).map(this::stateOf);
    }

    @Override
    public List<AccountState> accountsWithin(AccountId branch) {
        List<AccountId> ids = accounts.idsWithin(branch);
        List<AccountState> states = new ArrayList<>(ids.size());
        for (AccountId id : ids) {
            findAccount(id).ifPresent(states::add);
        }
        return Collections.unmodifiableList(states);
    }

    @Override
    public Money balanceBefore(Account account, Instant before) {
        return journal.balanceBefore(account, before);
    }

    @Override
    public List<Entry> entriesOf(Account account) {
        return journal.entriesOf(account);
    }

    @Override
    public List<StatementLine> statementLines(Account account, Instant from, Instant to) {
        return journal.statementLines(account, from, to);
    }

    @Override
    public List<TrialBalanceLine> totalsBefore(Instant before) {
        return accounts.opened().stream().map(opened -> journal.totalsBefore(opened.account(), before)).toList();
    }

    @Override
    public List<Hold> activeHoldsOn(HoldableAccount account) {
        return holds.activeOn(account);
    }

    @Override
    public Iterable<ChainRecord> chain() {
        return chainLog.records();
    }

    @Override
    public Optional<BrokenRecord> firstMismatchWithChain() {
        return Optional.empty();
    }

    @Override
    public void open(AccountOpened opened) {
        accounts.open(opened.account());
        chainLog.add(opened);
    }

    @Override
    public void changeStatus(AccountStatusChanged change) {
        accounts.changeStatus(change.accountId(), change.status());
        chainLog.add(change);
    }

    @Override
    public void markHeld(AccountMarkedHeld marked) {
        accounts.markHeld(marked.accountId());
        chainLog.add(marked);
    }

    @Override
    public int activeHoldsFrom(AccountId available) {
        return holds.activeCountFrom(available);
    }

    @Override
    public Map<AccountId, AccountState> accountsOf(Transaction transaction) {
        Map<AccountId, AccountState> states = HashMap.newHashMap(transaction.entries().size());
        for (Entry entry : transaction.entries()) {
            findAccount(entry.account().id()).ifPresent(opened -> states.put(opened.account().id(), opened));
        }
        return states;
    }

    @Override
    public Optional<RefundChain> refundChainOf(IdempotencyKey original) {
        return journal.postedWith(original)
                .map(posted -> new RefundChain(posted.transaction(), journal.refundChainOf(original)));
    }

    @Override
    public Optional<PostedTransaction> findPosted(IdempotencyKey key) {
        return journal.postedWith(key);
    }

    @Override
    public ChainTip chainTip() {
        return chainLog.tip();
    }

    @Override
    public void append(PostedTransaction posted) {
        journal.append(posted);
        chainLog.add(posted);
    }

    @Override
    public Optional<HoldState> findHold(IdempotencyKey key) {
        return holds.find(key);
    }

    @Override
    public void remember(Hold hold) {
        holds.remember(hold);
    }

    @Override
    public void settle(Hold hold) {
        holds.settle(hold);
    }

    private AccountState stateOf(OpenedAccount opened) {
        Account account = opened.account();
        return new AccountState(account, opened.status(), opened.held(), journal.balanceOf(account));
    }
}
