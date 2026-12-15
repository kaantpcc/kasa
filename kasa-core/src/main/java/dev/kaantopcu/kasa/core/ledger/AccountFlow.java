package dev.kaantopcu.kasa.core.ledger;

import dev.kaantopcu.kasa.core.account.Account;
import dev.kaantopcu.kasa.core.account.AccountId;
import dev.kaantopcu.kasa.core.account.AccountStatus;
import dev.kaantopcu.kasa.core.account.HoldableAccount;

import java.time.Clock;
import java.time.Instant;

final class AccountFlow {

    private final WriteStore store;
    private final Clock clock;

    AccountFlow(WriteStore store, Clock clock) {
        this.store = store;
        this.clock = clock;
    }

    void open(Account account) {
        requireOpenable(account);
        openIfNew(account);
    }

    void openHoldable(HoldableAccount account) {
        Account available = account.available();
        Account held = account.held();
        store.findAccount(held.id()).ifPresent(opened -> HoldRules.requireEmptyWhenFirstHeld(opened, held));
        requireOpenable(available);
        requireOpenable(held);
        openIfNew(available);
        openIfNew(held);
        markHeldIfNew(held.id());
    }

    void changeStatus(Account account, AccountStatus target) {
        AccountState opened = openedStateOf(account);
        if (opened.status() == target) {
            return;
        }
        AccountRules.requireNotClosed(opened);
        store.changeStatus(statusChange(account.id(), target));
    }

    void close(Account account) {
        AccountState opened = openedStateOf(account);
        if (opened.status() == AccountStatus.CLOSED) {
            return;
        }
        AccountRules.requireClosable(opened, store.activeHoldsFrom(account.id()));
        store.changeStatus(statusChange(account.id(), AccountStatus.CLOSED));
    }

    void markHeldIfNew(AccountId id) {
        boolean alreadyHeld = store.findAccount(id).map(AccountState::held).orElse(false);
        if (!alreadyHeld) {
            store.markHeld(markingHeld(id));
        }
    }

    private void requireOpenable(Account account) {
        store.findAccount(account.id()).ifPresent(opened -> AccountRules.requireOpenableAgain(opened, account));
    }

    private void openIfNew(Account account) {
        if (store.findAccount(account.id()).isEmpty()) {
            store.open(opening(account));
        }
    }

    private AccountState openedStateOf(Account account) {
        AccountState opened = store.findAccount(account.id())
                .orElseThrow(() -> new AccountNotOpenException(account.id()));
        AccountRules.requireSameDefinition(opened.account(), account);
        return opened;
    }

    private AccountOpened opening(Account account) {
        ChainTip tip = store.chainTip();
        Instant recordedAt = PostingFlow.nextRecordedAt(tip, clock.instant());
        Hash hash = HashChain.hashOf(tip.hash(), HashChain.canonicalOfOpening(account, recordedAt));
        return new AccountOpened(account, recordedAt, tip.hash(), hash);
    }

    private AccountStatusChanged statusChange(AccountId id, AccountStatus status) {
        ChainTip tip = store.chainTip();
        Instant recordedAt = PostingFlow.nextRecordedAt(tip, clock.instant());
        Hash hash = HashChain.hashOf(tip.hash(), HashChain.canonicalOfStatusChange(id, status, recordedAt));
        return new AccountStatusChanged(id, status, recordedAt, tip.hash(), hash);
    }

    private AccountMarkedHeld markingHeld(AccountId id) {
        ChainTip tip = store.chainTip();
        Instant recordedAt = PostingFlow.nextRecordedAt(tip, clock.instant());
        Hash hash = HashChain.hashOf(tip.hash(), HashChain.canonicalOfMarkingHeld(id, recordedAt));
        return new AccountMarkedHeld(id, recordedAt, tip.hash(), hash);
    }
}
