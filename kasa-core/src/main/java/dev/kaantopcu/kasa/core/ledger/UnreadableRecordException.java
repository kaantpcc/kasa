package dev.kaantopcu.kasa.core.ledger;

/**
 * Thrown by a {@link ReadStore} while its {@link ReadStore#chain()} is read, when the data stored for a record no
 * longer forms one. {@link LedgerReader#verifyChain()} reports it as {@link BrokenRecord.Reason#UNREADABLE}.
 */
public final class UnreadableRecordException extends RuntimeException {

    /**
     * The place of the record in the hash chain; the first record is at 1.
     */
    private final long position;

    /**
     * Creates the exception.
     *
     * @param position the place of the record in the hash chain; the first record is at 1
     * @param cause    why the record could not be read
     */
    public UnreadableRecordException(long position, Throwable cause) {
        super("Record %d of the hash chain cannot be read".formatted(position), cause);
        this.position = position;
    }

    /**
     * Returns the place of the record in the hash chain.
     *
     * @return the position; the first record is at 1
     */
    public long position() {
        return position;
    }
}
