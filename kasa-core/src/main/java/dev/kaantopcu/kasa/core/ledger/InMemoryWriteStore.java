package dev.kaantopcu.kasa.core.ledger;

import dev.kaantopcu.kasa.core.account.Account;
import dev.kaantopcu.kasa.core.account.AccountId;
import dev.kaantopcu.kasa.core.account.AccountStatus;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

// Not thread-safe on its own: InMemoryLedger calls it only while holding its write lock.
final class InMemoryWriteStore implements WriteStore {

    private final AccountRegistry accounts;
    private final Journal journal;
    private final HoldBook holds;

    InMemoryWriteStore(AccountRegistry accounts, Journal journal, HoldBook holds) {
        this.accounts = accounts;
        this.journal = journal;
        this.holds = holds;
    }

    @Override
    public Optional<AccountState> findAccount(AccountId id) {
        return accounts.find(id).map(this::stateOf);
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
        Map<AccountId, AccountState> states = new HashMap<>();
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

    private AccountState stateOf(Account opened) {
        AccountId id = opened.id();
        return new AccountState(opened, accounts.statusOf(id), accounts.isHeld(id), journal.balanceOf(opened));
    }

    private Optional<RefundLimits> refundLimitsOf(IdempotencyKey originalKey) {
        return journal.postedWith(originalKey)
                .map(original -> new RefundLimits(original.transaction(), journal.refundChainOf(originalKey)));
    }
}
