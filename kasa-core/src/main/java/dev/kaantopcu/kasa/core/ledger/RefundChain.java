package dev.kaantopcu.kasa.core.ledger;

import java.util.List;

// A refund can itself be reversed or refunded, so the chain holds every refund that leads back to the original.
record RefundChain(Transaction original, List<Transaction> refunds) {

    RefundChain {
        refunds = List.copyOf(refunds);
    }
}
