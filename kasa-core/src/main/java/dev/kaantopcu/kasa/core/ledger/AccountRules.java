package dev.kaantopcu.kasa.core.ledger;

import dev.kaantopcu.kasa.core.account.Account;
import dev.kaantopcu.kasa.core.account.AccountStatus;

final class AccountRules {

    private AccountRules() {
    }

    static void requireSameDefinition(Account opened, Account requested) {
        if (!opened.equals(requested)) {
            throw new AccountDefinitionConflictException(requested.id());
        }
    }

    static void requireOpenableAgain(AccountState opened, Account requested) {
        requireSameDefinition(opened.account(), requested);
        requireNotClosed(opened);
    }

    static void requireNotClosed(AccountState opened) {
        if (opened.status() == AccountStatus.CLOSED) {
            throw new AccountClosedException(opened.account().id());
        }
    }

    static void requireClosable(AccountState opened, int activeHolds) {
        if (activeHolds > 0) {
            throw new ActiveHoldsException(opened.account().id());
        }
        if (!opened.balance().isZero()) {
            throw new NonZeroBalanceException(opened.account().id(), opened.balance());
        }
    }
}
