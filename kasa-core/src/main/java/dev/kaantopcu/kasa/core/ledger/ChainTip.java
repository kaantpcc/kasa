package dev.kaantopcu.kasa.core.ledger;

import java.time.Instant;

record ChainTip(Hash hash, Instant recordedAt) {

    static final ChainTip EMPTY = new ChainTip(Hash.GENESIS, Instant.MIN);
}
