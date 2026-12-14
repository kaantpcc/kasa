package dev.kaantopcu.kasa.core.ledger;

import dev.kaantopcu.kasa.core.account.Account;
import dev.kaantopcu.kasa.core.account.AccountId;
import dev.kaantopcu.kasa.core.money.Money;

import java.util.Map;
import java.util.Optional;

// Everything the posting rules look at, loaded before the first rule runs, so that the same rules work
// for any storage (ADR-0024). An account or original sale that the ledger does not know is left out.
record Posting(Transaction transaction,
               Map<Account, Money> balanceChanges,
               Map<AccountId, AccountState> accounts,
               Optional<RefundLimits> refundLimits) {

    Posting(Transaction transaction, Map<AccountId, AccountState> accounts, Optional<RefundLimits> refundLimits) {
        this(transaction, transaction.balanceChanges(), Map.copyOf(accounts), refundLimits);
    }

    AccountState stateOf(Account account) {
        AccountState state = accounts.get(account.id());
        if (state == null) {
            throw new AccountNotOpenException(account.id());
        }
        return state;
    }
}
