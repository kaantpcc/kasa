package dev.kaantopcu.kasa.core.ledger;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;

final class PostingFlow {

    private final WriteStore store;
    private final Clock clock;

    PostingFlow(WriteStore store, Clock clock) {
        this.store = store;
        this.clock = clock;
    }

    void post(Transaction transaction) {
        Posting posting = store.load(transaction);
        HoldRules.requireOutsideHolds(posting);
        recordUnlessRepeated(posting);
    }

    void reverse(IdempotencyKey key) {
        PostedTransaction original = store.findPosted(key)
                .orElseThrow(() -> new TransactionNotFoundException(key));
        post(original.transaction().reversedOn(original.valueDate()));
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
        Instant recordedAt = tip.nextRecordedAt(clock.instant());
        LocalDate valueDate = transaction.valueDate().orElse(LocalDate.ofInstant(recordedAt, clock.getZone()));
        Hash hash = HashChain.hashOf(tip.hash(), HashChain.canonicalOf(transaction, recordedAt, valueDate));
        return new PostedTransaction(transaction, recordedAt, valueDate, tip.hash(), hash);
    }
}
