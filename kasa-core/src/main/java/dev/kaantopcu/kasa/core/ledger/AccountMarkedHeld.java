package dev.kaantopcu.kasa.core.ledger;

import dev.kaantopcu.kasa.core.account.AccountId;
import dev.kaantopcu.kasa.core.account.HoldableAccount;

import java.time.Instant;
import java.util.Objects;

/**
 * The moment an account became the held account of a {@link HoldableAccount}, as the ledger recorded it in its hash
 * chain. From then on only holds can change the account's balance.
 *
 * @param accountId    the account that became a held account
 * @param recordedAt   when the ledger recorded the change
 * @param previousHash the hash of the record before it, or {@link Hash#GENESIS} for the first
 * @param hash         the hash of this record's content and {@code previousHash}
 */
public record AccountMarkedHeld(AccountId accountId, Instant recordedAt, Hash previousHash, Hash hash)
        implements ChainRecord {

    /**
     * Creates a record of an account becoming a held account.
     *
     * @param accountId    the account that became a held account
     * @param recordedAt   when the ledger recorded the change
     * @param previousHash the hash of the record before it
     * @param hash         the hash of this record's content and {@code previousHash}
     */
    public AccountMarkedHeld {
        Objects.requireNonNull(accountId, "accountId");
        Objects.requireNonNull(recordedAt, "recordedAt");
        Objects.requireNonNull(previousHash, "previousHash");
        Objects.requireNonNull(hash, "hash");
    }
}
