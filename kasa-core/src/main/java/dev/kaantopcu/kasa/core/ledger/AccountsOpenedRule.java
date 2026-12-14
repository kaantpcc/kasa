package dev.kaantopcu.kasa.core.ledger;

final class AccountsOpenedRule implements PostingRule {

    @Override
    public void check(Posting posting) {
        for (Entry entry : posting.transaction().entries()) {
            AccountRules.requireSameDefinition(posting.stateOf(entry.account()).account(), entry.account());
        }
    }
}
