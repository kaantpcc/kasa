package dev.kaantopcu.kasa.core.ledger;

import dev.kaantopcu.kasa.core.account.Account;
import dev.kaantopcu.kasa.core.account.AccountId;
import dev.kaantopcu.kasa.core.money.Money;

import java.util.Collections;
import java.util.Map;
import java.util.Optional;

// Loaded before the first rule runs, so that the same rules work for any storage.
// An account or original sale that the ledger does not know is left out.
// The store builds the accounts map for this posting only, so it is wrapped instead of copied.
record Posting(Transaction transaction,
               Map<Account, Money> balanceChanges,
               Map<AccountId, AccountState> accounts,
               Optional<RefundLimits> refundLimits) {

    Posting(Transaction transaction, Map<AccountId, AccountState> accounts, Optional<RefundLimits> refundLimits) {
        this(transaction, transaction.balanceChanges(), Collections.unmodifiableMap(accounts), refundLimits);
    }

    Optional<AccountState> find(Account account) {
        return Optional.ofNullable(accounts.get(account.id()));
    }

    AccountState stateOf(Account account) {
        return find(account).orElseThrow(() -> new AccountNotOpenException(account.id()));
    }
}
