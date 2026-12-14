package dev.kaantopcu.kasa.core.ledger;

import dev.kaantopcu.kasa.core.account.Account;
import dev.kaantopcu.kasa.core.account.AccountStatus;

record OpenedAccount(Account account, AccountStatus status, boolean held) {

    OpenedAccount withStatus(AccountStatus newStatus) {
        return new OpenedAccount(account, newStatus, held);
    }

    OpenedAccount asHeld() {
        return new OpenedAccount(account, status, true);
    }
}
