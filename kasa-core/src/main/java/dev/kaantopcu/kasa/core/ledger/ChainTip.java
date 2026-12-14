package dev.kaantopcu.kasa.core.ledger;

import java.time.Instant;

record ChainTip(Hash hash, Instant recordedAt) {

    static final ChainTip EMPTY = new ChainTip(Hash.GENESIS, Instant.MIN);

    // Recording times never go backwards, even when the clock does (ADR-0012).
    Instant nextRecordedAt(Instant now) {
        if (now.isBefore(recordedAt)) {
            return recordedAt;
        }
        return now;
    }
}
