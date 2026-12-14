package dev.kaantopcu.kasa.core.ledger;

import dev.kaantopcu.kasa.core.account.Account;

final class AccountsOpenedRule implements PostingRule {

    @Override
    public void check(Posting posting) {
        for (Entry entry : posting.transaction().entries()) {
            requireSameDefinition(posting.stateOf(entry.account()), entry.account());
        }
    }

    private static void requireSameDefinition(AccountState opened, Account account) {
        if (!opened.account().equals(account)) {
            throw new AccountDefinitionConflictException(account.id());
        }
    }
}
