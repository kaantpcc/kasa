package dev.kaantopcu.kasa.core.ledger;

import dev.kaantopcu.kasa.core.account.Account;
import dev.kaantopcu.kasa.core.money.Money;

import java.util.Optional;

final class BalancePolicyRule implements PostingRule {

    @Override
    public void check(Posting posting) {
        posting.balanceChanges().forEach((account, change) -> requireSpendable(posting.stateOf(account), change));
    }

    private static void requireSpendable(AccountState state, Money change) {
        if (!change.isNegative()) {
            return;
        }
        Account account = state.account();
        Money requested = change.negate();
        Optional<Money> spendable = account.balancePolicy().spendable(state.balance());
        if (spendable.isPresent() && spendable.get().isLessThan(requested)) {
            throw new InsufficientFundsException(account.id(), spendable.get(), requested);
        }
    }
}
