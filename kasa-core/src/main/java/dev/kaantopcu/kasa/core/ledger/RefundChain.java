package dev.kaantopcu.kasa.core.ledger;

import java.util.List;
import java.util.Objects;

/**
 * A recorded transaction and every refund of it, including refunds of those refunds. The ledger uses it to
 * check how much can still be refunded. See {@link LedgerStore}.
 *
 * @param original the original transaction
 * @param refunds  every transaction whose refund chain leads back to {@code original}, in any order
 */
public record RefundChain(Transaction original, List<Transaction> refunds) {

    /**
     * Creates a refund chain.
     *
     * @param original the original transaction
     * @param refunds  the refunds, in any order; the list is copied
     */
    public RefundChain {
        Objects.requireNonNull(original, "original");
        refunds = List.copyOf(Objects.requireNonNull(refunds, "refunds"));
    }
}
