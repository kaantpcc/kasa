package dev.kaantopcu.kasa.core.ledger;

import dev.kaantopcu.kasa.core.account.Account;

import java.time.Instant;
import java.util.Objects;

/**
 * The opening of an account, as the ledger recorded it in its hash chain.
 *
 * <p>An account's definition cannot change after it is opened, so this record covers all of it: id, currency,
 * normal balance and balance policy.
 *
 * @param account      the opened account
 * @param recordedAt   when the ledger recorded the opening
 * @param previousHash the hash of the record before it, or {@link Hash#GENESIS} for the first
 * @param hash         the hash of this record's content and {@code previousHash}
 */
public record AccountOpened(Account account, Instant recordedAt, Hash previousHash, Hash hash) implements ChainRecord {

    /**
     * Creates a record of an opening.
     *
     * @param account      the opened account
     * @param recordedAt   when the ledger recorded the opening
     * @param previousHash the hash of the record before it
     * @param hash         the hash of this record's content and {@code previousHash}
     */
    public AccountOpened {
        Objects.requireNonNull(account, "account");
        Objects.requireNonNull(recordedAt, "recordedAt");
        Objects.requireNonNull(previousHash, "previousHash");
        Objects.requireNonNull(hash, "hash");
    }
}
