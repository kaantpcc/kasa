package dev.kaantopcu.kasa.core.ledger;

import dev.kaantopcu.kasa.core.account.AccountStatus;
import dev.kaantopcu.kasa.core.money.Money;

final class AccountStatusRule implements PostingRule {

    @Override
    public void check(Posting posting) {
        posting.balanceChanges().forEach((account, change) -> requireMovementAllowed(posting.stateOf(account), change));
    }

    private static void requireMovementAllowed(AccountState state, Money change) {
        AccountStatus status = state.status();
        if (!status.acceptsMovements()) {
            throw new AccountClosedException(state.account().id());
        }
        if (change.isNegative() && !status.allowsOutgoingMoney()) {
            throw new AccountFrozenException(state.account().id());
        }
    }
}
