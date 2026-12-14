package dev.kaantopcu.kasa.core.ledger;

import dev.kaantopcu.kasa.core.account.Account;
import dev.kaantopcu.kasa.core.account.AccountId;
import dev.kaantopcu.kasa.core.account.Side;
import dev.kaantopcu.kasa.core.money.Money;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

// The maps only make lookups fast; the posted transactions are the source of truth.
final class Journal {

    private final Map<IdempotencyKey, PostedTransaction> postedByKey = new HashMap<>();
    private final List<PostedTransaction> postedInOrder = new ArrayList<>();
    private final Map<AccountId, AccountHistory> historiesByAccount = new HashMap<>();
    private final Map<IdempotencyKey, List<PostedTransaction>> refundsByOriginal = new HashMap<>();

    void append(PostedTransaction posted) {
        Transaction transaction = posted.transaction();
        postedByKey.put(transaction.idempotencyKey(), posted);
        postedInOrder.add(posted);
        transaction.refundOf().ifPresent(originalKey ->
                refundsByOriginal.computeIfAbsent(originalKey, key -> new ArrayList<>()).add(posted));
        for (Entry entry : transaction.entries()) {
            Account account = entry.account();
            historiesByAccount.computeIfAbsent(account.id(), id -> new AccountHistory(account)).record(posted, entry);
        }
    }

    Optional<PostedTransaction> postedWith(IdempotencyKey key) {
        return Optional.ofNullable(postedByKey.get(key));
    }

    // Includes refunds and reversals of those refunds, at any depth.
    List<Transaction> refundChainOf(IdempotencyKey originalKey) {
        List<Transaction> chain = new ArrayList<>();
        Deque<IdempotencyKey> pending = new ArrayDeque<>(List.of(originalKey));
        while (!pending.isEmpty()) {
            for (PostedTransaction refund : refundsByOriginal.getOrDefault(pending.pop(), List.of())) {
                chain.add(refund.transaction());
                pending.push(refund.transaction().idempotencyKey());
            }
        }
        return List.copyOf(chain);
    }

    ChainTip tip() {
        if (postedInOrder.isEmpty()) {
            return ChainTip.EMPTY;
        }
        PostedTransaction latest = postedInOrder.getLast();
        return new ChainTip(latest.hash(), latest.recordedAt());
    }

    List<PostedTransaction> postedInOrder() {
        return Collections.unmodifiableList(postedInOrder);
    }

    Money balanceOf(Account account) {
        return historyOf(account).balance();
    }

    Money balanceBefore(Account account, Instant before) {
        return historyOf(account).balanceBefore(before);
    }

    List<Entry> entriesOf(Account account) {
        return historyOf(account).entries();
    }

    TrialBalanceLine totalsBefore(Account account, Instant before) {
        AccountHistory history = historyOf(account);
        return new TrialBalanceLine(account,
                history.totalBefore(before, Side.DEBIT), history.totalBefore(before, Side.CREDIT));
    }

    List<StatementLine> statementLines(Account account, Instant from, Instant to) {
        return historyOf(account).linesBetween(from, to);
    }

    private AccountHistory historyOf(Account account) {
        AccountHistory history = historiesByAccount.get(account.id());
        if (history == null) {
            return new AccountHistory(account);
        }
        return history;
    }
}
