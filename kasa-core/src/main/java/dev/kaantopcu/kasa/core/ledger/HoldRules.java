package dev.kaantopcu.kasa.core.ledger;

import dev.kaantopcu.kasa.core.account.Account;

final class HoldRules {

    private HoldRules() {
    }

    static void requireOutsideHolds(Posting posting) {
        for (Entry entry : posting.transaction().entries()) {
            posting.find(entry.account()).ifPresent(HoldRules::requireNotHeld);
        }
    }

    static void requireNotHeld(AccountState account) {
        if (account.held()) {
            throw new HeldAccountPostingException(account.account().id());
        }
    }

    // An account opened with another definition is left to the definition check, which names the real problem.
    static void requireEmptyWhenFirstHeld(AccountState opened, Account held) {
        if (opened.held() || !opened.account().equals(held)) {
            return;
        }
        if (!opened.balance().isZero()) {
            throw new HeldAccountNotEmptyException(held.id(), opened.balance());
        }
    }

    static void requireUnsettled(HoldState state) {
        if (!state.active()) {
            throw new HoldAlreadySettledException(state.hold().key());
        }
    }
}
