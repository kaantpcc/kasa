package dev.kaantopcu.kasa.core.ledger;

import java.util.Objects;

/**
 * Where a ledger's stored data stops being trustworthy, and why. See {@link LedgerReader#verifyChain()}.
 *
 * @param position the place of the record in the hash chain; the first record is at 1
 * @param reason   what is wrong with it
 */
public record BrokenRecord(long position, Reason reason) {

    private static final long FIRST_POSITION = 1;

    /**
     * Creates a broken record.
     *
     * @param position the place of the record in the hash chain; the first record is at 1
     * @param reason   what is wrong with it
     * @throws IllegalArgumentException if {@code position} is less than 1
     */
    public BrokenRecord {
        Objects.requireNonNull(reason, "reason");
        if (position < FIRST_POSITION) {
            throw new IllegalArgumentException("Position must be at least 1, got %d".formatted(position));
        }
    }

    /**
     * What can be wrong with a record. Later versions may add reasons.
     */
    public enum Reason {

        /**
         * The record does not match its hash, or does not link to the record before it: it was changed, or a record
         * was removed or moved.
         */
        HASH_MISMATCH,

        /**
         * The stored data no longer forms a record, for example because its entries are missing or do not balance.
         */
        UNREADABLE,

        /**
         * The record itself is intact, but a balance stored with it is not the balance its account had after it.
         */
        WRONG_BALANCE,

        /**
         * The record itself is intact, but what is stored about the hold it placed, captured or released does not
         * match it.
         */
        WRONG_HOLD
    }
}
