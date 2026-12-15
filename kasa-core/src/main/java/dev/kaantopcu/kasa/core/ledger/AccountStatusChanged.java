package dev.kaantopcu.kasa.core.ledger;

import dev.kaantopcu.kasa.core.account.AccountId;
import dev.kaantopcu.kasa.core.account.AccountStatus;

import java.time.Instant;
import java.util.Objects;

/**
 * A change to an account's status, such as freezing or closing it, as the ledger recorded it in its hash chain.
 *
 * @param accountId    the account whose status changed
 * @param status       the new status
 * @param recordedAt   when the ledger recorded the change
 * @param previousHash the hash of the record before it, or {@link Hash#GENESIS} for the first
 * @param hash         the hash of this record's content and {@code previousHash}
 */
public record AccountStatusChanged(AccountId accountId,
                                   AccountStatus status,
                                   Instant recordedAt,
                                   Hash previousHash,
                                   Hash hash) implements ChainRecord {

    /**
     * Creates a record of a status change.
     *
     * @param accountId    the account whose status changed
     * @param status       the new status
     * @param recordedAt   when the ledger recorded the change
     * @param previousHash the hash of the record before it
     * @param hash         the hash of this record's content and {@code previousHash}
     */
    public AccountStatusChanged {
        Objects.requireNonNull(accountId, "accountId");
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(recordedAt, "recordedAt");
        Objects.requireNonNull(previousHash, "previousHash");
        Objects.requireNonNull(hash, "hash");
    }
}
