package dev.kaantopcu.kasa.core.ledger;

import dev.kaantopcu.kasa.core.account.Account;
import dev.kaantopcu.kasa.core.account.AccountStatus;
import dev.kaantopcu.kasa.core.account.HoldableAccount;

final class AccountFlow {

    private final WriteStore store;

    AccountFlow(WriteStore store) {
        this.store = store;
    }

    void open(Account account) {
        requireOpenable(account);
        store.open(account);
    }

    void openHoldable(HoldableAccount account) {
        Account available = account.available();
        Account held = account.held();
        store.findAccount(held.id()).ifPresent(opened -> HoldRules.requireEmptyWhenFirstHeld(opened, held));
        requireOpenable(available);
        requireOpenable(held);
        store.open(available);
        store.open(held);
        store.markHeld(held.id());
    }

    void changeStatus(Account account, AccountStatus target) {
        AccountState opened = openedStateOf(account);
        if (opened.status() == target) {
            return;
        }
        AccountRules.requireNotClosed(opened);
        store.changeStatus(account.id(), target);
    }

    void close(Account account) {
        AccountState opened = openedStateOf(account);
        if (opened.status() == AccountStatus.CLOSED) {
            return;
        }
        AccountRules.requireClosable(opened, store.activeHoldsFrom(account.id()));
        store.changeStatus(account.id(), AccountStatus.CLOSED);
    }

    private void requireOpenable(Account account) {
        store.findAccount(account.id()).ifPresent(opened -> AccountRules.requireOpenableAgain(opened, account));
    }

    private AccountState openedStateOf(Account account) {
        AccountState opened = store.findAccount(account.id())
                .orElseThrow(() -> new AccountNotOpenException(account.id()));
        AccountRules.requireSameDefinition(opened.account(), account);
        return opened;
    }
}
