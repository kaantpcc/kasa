package dev.kaantopcu.kasa.core.ledger;

import dev.kaantopcu.kasa.core.account.Account;
import dev.kaantopcu.kasa.core.account.AccountId;
import dev.kaantopcu.kasa.core.account.AccountStatus;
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
    public Iterable<PostedTransaction> chain() {
        return journal.postedInOrder();
    }

    @Override
    public void open(Account account) {
        accounts.open(account);
    }

    @Override
    public void changeStatus(AccountId id, AccountStatus status) {
        accounts.changeStatus(id, status);
    }

    @Override
    public void markHeld(AccountId id) {
        accounts.markHeld(id);
    }

    @Override
    public int activeHoldsFrom(AccountId available) {
        return holds.activeCountFrom(available);
    }

    @Override
    public Posting load(Transaction transaction) {
        Map<AccountId, AccountState> states = HashMap.newHashMap(transaction.entries().size());
        for (Entry entry : transaction.entries()) {
            findAccount(entry.account().id()).ifPresent(opened -> states.put(opened.account().id(), opened));
        }
        return new Posting(transaction, states, transaction.refundOf().flatMap(this::refundLimitsOf));
    }

    @Override
    public Optional<PostedTransaction> findPosted(IdempotencyKey key) {
        return journal.postedWith(key);
    }

    @Override
    public ChainTip chainTip() {
        return journal.tip();
    }

    @Override
    public void append(PostedTransaction posted) {
        journal.append(posted);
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

    private Optional<RefundLimits> refundLimitsOf(IdempotencyKey originalKey) {
        return journal.postedWith(originalKey)
                .map(original -> new RefundLimits(original.transaction(), journal.refundChainOf(originalKey)));
    }
}
