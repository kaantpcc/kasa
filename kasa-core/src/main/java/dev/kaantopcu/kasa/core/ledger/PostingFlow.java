package dev.kaantopcu.kasa.core.ledger;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Optional;

final class PostingFlow {

    private final WriteStore store;
    private final Clock clock;

    PostingFlow(WriteStore store, Clock clock) {
        this.store = store;
        this.clock = clock;
    }

    void post(Transaction transaction) {
        Posting posting = load(transaction);
        HoldRules.requireOutsideHolds(posting);
        recordUnlessRepeated(posting);
    }

    void reverse(IdempotencyKey key) {
        PostedTransaction original = store.findPosted(key)
                .orElseThrow(() -> new TransactionNotFoundException(key));
        post(original.transaction().reversedOn(original.valueDate()));
    }

    Posting load(Transaction transaction) {
        Optional<RefundLimits> refundLimits = transaction.refundOf()
                .flatMap(store::refundChainOf)
                .map(RefundLimits::new);
        return new Posting(transaction, store.accountsOf(transaction), refundLimits);
    }

    void recordUnlessRepeated(Posting posting) {
        Transaction transaction = posting.transaction();
        Optional<PostedTransaction> existing = store.findPosted(transaction.idempotencyKey());
        if (existing.isPresent()) {
            existing.get().requireRepeatedBy(transaction);
            return;
        }
        record(posting);
    }

    void record(Posting posting) {
        PostingRules.check(posting);
        store.append(stamp(posting.transaction()));
    }

    private PostedTransaction stamp(Transaction transaction) {
        ChainTip tip = store.chainTip();
        Instant recordedAt = nextRecordedAt(tip, clock.instant());
        LocalDate valueDate = transaction.valueDate().orElse(LocalDate.ofInstant(recordedAt, clock.getZone()));
        Hash hash = HashChain.hashOf(tip.hash(), HashChain.canonicalOf(transaction, recordedAt, valueDate));
        return new PostedTransaction(transaction, recordedAt, valueDate, tip.hash(), hash);
    }

    // Recording times never go backwards, even when the clock does. They keep only microseconds, as databases do,
    // so a record read back from a database has the same hash.
    static Instant nextRecordedAt(ChainTip tip, Instant now) {
        Instant current = now.truncatedTo(ChronoUnit.MICROS);
        if (current.isBefore(tip.recordedAt())) {
            return tip.recordedAt();
        }
        return current;
    }
}
