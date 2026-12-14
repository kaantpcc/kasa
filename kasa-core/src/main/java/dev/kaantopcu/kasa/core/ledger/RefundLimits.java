package dev.kaantopcu.kasa.core.ledger;

import dev.kaantopcu.kasa.core.account.Account;
import dev.kaantopcu.kasa.core.money.Money;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

final class RefundLimits {

    private final Map<Account, Money> originalChanges;
    private final Map<Account, Money> refundedChanges;

    // A refund can itself be reversed or refunded; those later transactions give money back to the original,
    // so every transaction in the refund chain counts towards what has been refunded so far.
    RefundLimits(Transaction original, List<Transaction> refundChain) {
        this.originalChanges = original.balanceChanges();
        this.refundedChanges = netChangesOf(refundChain);
    }

    void requireRefundable(Account account, Money change) {
        Money zero = Money.zero(account.currency());
        Money originalChange = originalChanges.getOrDefault(account, zero);
        Money alreadyRefunded = inRefundDirection(refundedChanges.getOrDefault(account, zero), originalChange);
        Money refundable = inRefundDirection(originalChange.negate(), originalChange).subtract(alreadyRefunded);
        Money requested = inRefundDirection(change, originalChange);
        if (requested.isNegative() || requested.isGreaterThan(refundable)) {
            throw new RefundExceedsOriginalException(account.id(), refundable, requested);
        }
    }

    private static Map<Account, Money> netChangesOf(List<Transaction> transactions) {
        Map<Account, Money> netChanges = new HashMap<>();
        for (Transaction transaction : transactions) {
            transaction.balanceChanges().forEach((account, change) -> netChanges.merge(account, change, Money::add));
        }
        return netChanges;
    }

    private static Money inRefundDirection(Money amount, Money originalChange) {
        if (originalChange.isNegative()) {
            return amount;
        }
        return amount.negate();
    }
}
