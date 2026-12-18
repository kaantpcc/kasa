package dev.kaantopcu.kasa.core.ledger;

import dev.kaantopcu.kasa.core.account.Account;
import dev.kaantopcu.kasa.core.money.Money;

import java.util.Optional;
import java.util.function.Function;

final class HoldFlow {

    private final WriteStore store;
    private final PostingFlow postings;
    private final AccountFlow accounts;

    HoldFlow(WriteStore store, PostingFlow postings, AccountFlow accounts) {
        this.store = store;
        this.postings = postings;
        this.accounts = accounts;
    }

    void place(Hold hold) {
        Account held = hold.account().held();
        Posting posting = postings.load(hold.place());
        posting.find(held).ifPresent(opened -> HoldRules.requireEmptyWhenFirstHeld(opened, held));
        postings.recordUnlessRepeated(posting);
        accounts.markHeldIfNew(held.id());
        store.remember(hold);
    }

    void capture(IdempotencyKey holdKey, Account destination, Money amount) {
        store.findAccount(destination.id()).ifPresent(HoldRules::requireNotHeld);
        settle(holdKey, hold -> hold.capture(destination, amount));
    }

    void release(IdempotencyKey holdKey) {
        settle(holdKey, Hold::release);
    }

    private void settle(IdempotencyKey holdKey, Function<Hold, Transaction> settlement) {
        HoldState state = store.findHold(holdKey).orElseThrow(() -> new TransactionNotFoundException(holdKey));
        Transaction transaction = settlement.apply(state.hold());
        if (!state.active() && isAlreadyPosted(transaction)) {
            return;
        }
        HoldRules.requireUnsettled(state);
        postings.record(postings.load(transaction));
        store.settle(state.hold());
    }

    private boolean isAlreadyPosted(Transaction transaction) {
        Optional<PostedTransaction> existing = store.findPosted(transaction.idempotencyKey());
        return existing.isPresent() && existing.get().transaction().equals(transaction);
    }
}
