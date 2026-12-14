package dev.kaantopcu.kasa.core.ledger;

import dev.kaantopcu.kasa.core.account.Account;
import dev.kaantopcu.kasa.core.money.Money;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class RefundHistory {

    private final Money zero;
    private final Map<IdempotencyKey, Money> changesByKey = new LinkedHashMap<>();
    private final Map<IdempotencyKey, Set<IdempotencyKey>> refundsByOriginal = new LinkedHashMap<>();

    RefundHistory(Account account, List<StatementLine> lines) {
        this.zero = Money.zero(account.currency());
        lines.forEach(this::add);
    }

    Set<IdempotencyKey> refundedOriginals() {
        return Collections.unmodifiableSet(refundsByOriginal.keySet());
    }

    Money originalChange(IdempotencyKey key) {
        return changesByKey.getOrDefault(key, zero);
    }

    Money leftOf(IdempotencyKey key) {
        return originalChange(key).add(netRefunded(key));
    }

    private void add(StatementLine line) {
        IdempotencyKey key = line.idempotencyKey();
        changesByKey.merge(key, line.entry().balanceChange(), Money::add);
        line.posted().transaction().refundOf().ifPresent(originalKey ->
                refundsByOriginal.computeIfAbsent(originalKey, original -> new LinkedHashSet<>()).add(key));
    }

    private Money netRefunded(IdempotencyKey originalKey) {
        Money total = zero;
        for (IdempotencyKey refundKey : refundsByOriginal.getOrDefault(originalKey, Set.of())) {
            total = total.add(leftOf(refundKey));
        }
        return total;
    }
}
