package dev.kaantopcu.kasa.core.ledger;

import java.util.List;

final class PostingRules {

    // When a transaction breaks several rules, the first one decides which exception the caller gets.
    private static final List<PostingRule> IN_ORDER = List.of(
            new AccountsOpenedRule(),
            new RefundLimitRule(),
            new AccountStatusRule(),
            new BalancePolicyRule());

    private PostingRules() {
    }

    static void check(Posting posting) {
        for (PostingRule rule : IN_ORDER) {
            rule.check(posting);
        }
    }
}
