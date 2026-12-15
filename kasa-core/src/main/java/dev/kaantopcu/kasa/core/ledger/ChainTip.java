package dev.kaantopcu.kasa.core.ledger;

import java.time.Instant;
import java.util.Objects;

/**
 * The end of the hash chain: what the next record links to. See {@link LedgerStore}.
 *
 * @param hash       the hash of the latest record
 * @param recordedAt when the latest record was recorded
 */
public record ChainTip(Hash hash, Instant recordedAt) {

    /**
     * The tip of a ledger with nothing recorded: {@link Hash#GENESIS} and {@link Instant#MIN}.
     */
    public static final ChainTip EMPTY = new ChainTip(Hash.GENESIS, Instant.MIN);

    /**
     * Creates a chain tip.
     *
     * @param hash       the hash of the latest record
     * @param recordedAt when the latest record was recorded
     */
    public ChainTip {
        Objects.requireNonNull(hash, "hash");
        Objects.requireNonNull(recordedAt, "recordedAt");
    }
}
