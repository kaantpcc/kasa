package dev.kaantopcu.kasa.core.ledger;

import java.time.Instant;

/**
 * Something the ledger recorded in its hash chain: a transaction or a change to an account.
 *
 * <p>Every record links to the one recorded before it through {@link #previousHash()}, and recording times never
 * go backwards along the chain. Changing, removing or reordering a record breaks the chain, and
 * {@link LedgerReader#verifyChain()} finds it.
 *
 * <p>Instances are created by the ledger. A {@link LedgerStore} saves them and gives them back unchanged.
 */
public sealed interface ChainRecord permits PostedTransaction, AccountOpened, AccountStatusChanged, AccountMarkedHeld {

    /**
     * Returns when the ledger recorded this.
     *
     * @return the recording time, to the microsecond; never earlier than that of the record before it
     */
    Instant recordedAt();

    /**
     * Returns the hash of the record before this one.
     *
     * @return the previous record's hash, or {@link Hash#GENESIS} for the first record
     */
    Hash previousHash();

    /**
     * Returns the hash of this record.
     *
     * @return the hash of this record's content and {@link #previousHash()}
     */
    Hash hash();
}
